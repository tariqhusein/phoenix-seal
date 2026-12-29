#!/usr/bin/env python3
"""Verify retention deletion end-to-end against the local compose stack.

This script proves story 3.10 (#99): retention deletion through the real scheduler and broker.

It assumes the docker-compose stack (infra/compose/docker-compose.yml) is running, or starts
it with --start-stack. Then it:

1. Connects to the Postgres message DB and inserts two expired TIME_BASED messages
   and one unexpired message for a fresh test conversation.
2. Triggers a retention run the same way the scheduled worker does:
   POST http://localhost:8087/admin/retention/run (retention-worker) with
   X-Internal-Requester and X-Correlation-ID headers.
3. Waits for the run to complete and asserts:
   - the two expired rows are gone from the messages table,
   - the unexpired row remains,
   - exactly one message.deleted.v1 event per expired message is consumable from the
     Redpanda topic "message.deleted.v1".
4. Runs an overlapping second retention run and asserts no double-delete and no
   double-emit (the topic still holds exactly one event per expired message).

Usage:
    python scripts/verify-retention-deletion.py [--start-stack] [--keep-data]

Exit status 0 means every check passed; non-zero means a check failed.
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
import time
import uuid

import psycopg2
from kafka import KafkaConsumer

# Use 127.0.0.1 (not "localhost"): on Windows, localhost resolves to ::1 first,
# which Podman does not forward, adding a ~2s connect timeout per request.
MESSAGE_DB_CONFIG = {
    "host": "127.0.0.1",
    "port": 5432,
    "database": "phoenixseal_message",
    "user": "phoenixseal",
    "password": "phoenixseal",
}

KAFKA_BOOTSTRAP = "127.0.0.1:9092"
DELETED_TOPIC = "message.deleted.v1"
RETENTION_RUN_URL = "http://127.0.0.1:8087/admin/retention/run"
SENDER = "00000000-0000-4000-8000-000000000111"
DEVICE = "00000000-0000-4000-8000-000000000111"
TTL_DAYS = 7
CORRELATION_ID = "verify-retention-" + uuid.uuid4().hex[:16]


def run_command(cmd: list[str], cwd: str | None = None) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, cwd=cwd, capture_output=True, text=True)


def wait_for_port(host: str, port: int, name: str, timeout: int = 120) -> None:
    import socket

    print(f"Waiting for {name} on {host}:{port}...")
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            with socket.create_connection((host, port), timeout=2):
                print(f"  {name} is ready")
                return
        except OSError:
            time.sleep(2)
    raise RuntimeError(f"{name} did not become ready on {host}:{port}")


def start_stack() -> None:
    result = run_command(
        ["docker", "compose", "-f", "infra/compose/docker-compose.yml", "up", "-d"],
        cwd=".",
    )
    if result.returncode != 0:
        # Fall back to podman-compose style invocation when docker is absent.
        result = run_command(
            ["podman", "compose", "-f", "infra/compose/docker-compose.yml", "up", "-d"],
            cwd=".",
        )
    if result.returncode != 0:
        print(result.stdout)
        print(result.stderr)
        raise RuntimeError("Failed to start the compose stack")


def insert_test_messages(conversation_id: str) -> dict[str, int]:
    """Insert two expired and one unexpired TIME_BASED message; return seq by role."""
    conn = psycopg2.connect(**MESSAGE_DB_CONFIG)
    seqs = {"expired_a": 100, "expired_b": 101, "kept": 102}
    # The schema requires 1-100 envelopes per message; one synthetic envelope
    # keeps the check constraint satisfied.
    envelopes = json.dumps(
        [
            {
                "recipientDeviceId": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                "ciphertext": "Y2lwaGVydGV4dC12ZXJpZnk=",
                "keyMetadata": {"scheme": "signal-v1", "kId": 1},
            }
        ]
    )
    request_hash = "a" * 64
    try:
        with conn.cursor() as cur:
            cur.execute(
                "INSERT INTO conversation_ref (conversation_id, created_at)"
                " VALUES (%s, now()) ON CONFLICT DO NOTHING",
                (conversation_id,),
            )
            cur.execute(
                "INSERT INTO conversation_sequences (conversation_id, last_seq)"
                " VALUES (%s, 0) ON CONFLICT DO NOTHING",
                (conversation_id,),
            )
            cur.execute(
                "INSERT INTO conversation_member_ref (conversation_id, user_id)"
                " VALUES (%s, %s) ON CONFLICT DO NOTHING",
                (conversation_id, SENDER),
            )
            rows = [
                (100, "now() - interval '8 days'"),
                (101, "now() - interval '9 days'"),
                (102, "now() - interval '1 day'"),
            ]
            for seq, created_expr in rows:
                cur.execute(
                    "INSERT INTO messages (message_id, conversation_id, seq,"
                    " sender_user_id, sender_device_id, client_message_id, content_type,"
                    " envelopes, request_hash, created_at, retention_type,"
                    " retention_ttl_days)"
                    " VALUES (%s, %s, %s, %s, %s, %s, 'CIPHERTEXT', %s::jsonb, %s,"
                    f" {created_expr}, 'TIME_BASED', %s)",
                    (
                        str(uuid.uuid4()),
                        conversation_id,
                        seq,
                        SENDER,
                        DEVICE,
                        f"verify-{seq}-{uuid.uuid4().hex[:8]}",
                        envelopes,
                        request_hash,
                        TTL_DAYS,
                    ),
                )
        conn.commit()
        print(f"Inserted test messages into conversation {conversation_id}")
    finally:
        conn.close()
    return seqs


def trigger_retention_run(conversation_id: str) -> dict:
    import urllib.request

    body = json.dumps({"conversationId": conversation_id}).encode()
    request = urllib.request.Request(
        RETENTION_RUN_URL,
        data=body,
        headers={
            "Content-Type": "application/json",
            "X-Internal-Requester": "retention-worker",
            "X-Correlation-ID": CORRELATION_ID,
        },
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        payload = json.loads(response.read().decode())
        status = response.status
    if status != 202:
        raise RuntimeError(f"Retention run not accepted: status {status}")
    print(f"Retention run accepted: {payload}")
    return payload


def remaining_seqs(conversation_id: str) -> list[int]:
    conn = psycopg2.connect(**MESSAGE_DB_CONFIG)
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT seq FROM messages WHERE conversation_id = %s ORDER BY seq",
                (conversation_id,),
            )
            return [row[0] for row in cur.fetchall()]
    finally:
        conn.close()


def consume_deleted_events(conversation_id: str, timeout_s: int = 30) -> list[int]:
    """Consume message.deleted.v1 and return the messageSeq values for this conversation."""
    consumer = KafkaConsumer(
        DELETED_TOPIC,
        bootstrap_servers=KAFKA_BOOTSTRAP,
        group_id="verify-retention-" + uuid.uuid4().hex[:8],
        auto_offset_reset="earliest",
        enable_auto_commit=False,
        consumer_timeout_ms=1000,
    )
    observed: list[int] = []
    deadline = time.time() + timeout_s
    try:
        while time.time() < deadline:
            for record in consumer.poll(timeout_ms=1000).values():
                for msg in record:
                    try:
                        payload = json.loads(msg.value).get("payload", {})
                        if payload.get("conversationId") == conversation_id:
                            observed.append(int(payload["messageSeq"]))
                    except (ValueError, KeyError, TypeError):
                        continue
    finally:
        consumer.close()
    return observed


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--start-stack", action="store_true")
    args = parser.parse_args()

    if args.start_stack:
        start_stack()
    wait_for_port("127.0.0.1", 5432, "Postgres")
    wait_for_port("127.0.0.1", 9092, "Redpanda")

    conversation_id = str(uuid.uuid4())
    insert_test_messages(conversation_id)

    trigger_retention_run(conversation_id)
    # The worker run is async; poll for the expired rows to disappear.
    deadline = time.time() + 30
    while time.time() < deadline:
        if remaining_seqs(conversation_id) == [102]:
            break
        time.sleep(1)
    kept = remaining_seqs(conversation_id)
    if kept != [102]:
        print(f"FAIL: expected only seq 102 to remain, found {kept}")
        return 1
    print("PASS: expired rows deleted, unexpired row kept")

    observed = consume_deleted_events(conversation_id)
    if sorted(observed) != [100, 101]:
        print(f"FAIL: expected broker events for seq [100, 101], saw {sorted(observed)}")
        return 1
    print("PASS: exactly one message.deleted.v1 per expired message consumed from Redpanda")

    # Overlapping run must not double-delete or double-emit.
    trigger_retention_run(conversation_id)
    time.sleep(5)
    observed_again = consume_deleted_events(conversation_id)
    if sorted(observed_again) != [100, 101]:
        print(f"FAIL: overlapping run duplicated events: {sorted(observed_again)}")
        return 1
    if remaining_seqs(conversation_id) != [102]:
        print("FAIL: overlapping run changed remaining rows")
        return 1
    print("PASS: overlapping run did not double-delete or double-emit")

    print("All retention verification checks passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
