#!/usr/bin/env python3
"""Verify encrypted media presigned URLs end-to-end against the local compose stack.

This script proves story 4.2 (#22): clients move opaque ciphertext directly between their
device and object storage through presigned URLs, the Media Service stores metadata only,
deletion linkage removes blob + metadata idempotently, orphan sweeps stay at zero, and the
media-flow metrics are readable.

Assumes the docker-compose stack (infra/compose/docker-compose.yml) is running, or starts
it with --start-stack. Steps:

1. Seeds a test conversation participant in media-db (the Media Service's own store).
2. Refuses a declared size over 10 MiB without issuing a URL or storing metadata.
3. Issues a presigned PUT URL scoped to one pending blob, PUTs opaque ciphertext directly
   to MinIO, and confirms the upload; metadata is registered CONFIRMED with the final key.
4. Issues a presigned GET URL to a participant and downloads the same opaque bytes from
   MinIO; a non-participant gets the same 404 problem as an unknown media id, and a
   tampered/out-of-scope URL fails cleanly before a fresh URL succeeds.
5. Issues an abandoned upload, verifies it counts in the abandoned-upload GC gauge, and
   removes it through the internal deletion seam.
6. Publishes message.deleted.v1 with mediaId to Redpanda; the Media Service consumer
   removes the blob and metadata, a later download returns 404, and a duplicate event is
   harmless.
7. Scans MinIO and media-db for orphans (confirmed blobs without metadata and metadata
   without blobs) and asserts both counts are zero.
8. Verifies the media-flow Prometheus counters exist and advanced consistently.

Usage:
    python scripts/verify-media-flow.py [--start-stack]

Exit status 0 means every check passed; non-zero means a check failed.
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import os
import shutil
import socket
import subprocess
import sys
import time
import uuid
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from urllib.parse import quote, urlparse

import psycopg2
import requests

MEDIA_SERVICE_URL = "http://localhost:8090"
MINIO_ENDPOINT = "http://localhost:9000"
MINIO_BUCKET = "phoenixseal-media"
MINIO_ACCESS_KEY = os.environ.get("MINIO_ROOT_USER", "minioadmin")
MINIO_SECRET_KEY = os.environ.get("MINIO_ROOT_PASSWORD", "minioadmin")
MINIO_REGION = "us-east-1"

MEDIA_DB_CONFIG = {
    "host": "localhost",
    "port": 5432,
    "database": "phoenixseal_media",
    "user": "phoenixseal",
    "password": "phoenixseal",
}

MAX_MEDIA_BYTES = 10_485_760
UPLOAD_TTL_SECONDS = 120
DOWNLOAD_TTL_SECONDS = 60
REDPANDA_CONTAINER = "phoenixseal-redpanda"
DELETED_TOPIC = "message.deleted.v1"

EXPECTED_METRICS = [
    "media_urls_issued_total",
    "media_urls_confirmed_total",
    "media_oversize_refused_total",
    "media_expired_url_failures_total",
    "media_downloads_issued_total",
    "media_downloads_served_total",
    "media_abandoned_upload_gc_count",
]


def run_command(
    cmd: list[str], cwd: str | None = None, input_text: str | None = None
) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, cwd=cwd, input=input_text, capture_output=True, text=True)


def wait_for_port(host: str, port: int, name: str, timeout: int = 120) -> None:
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


def wait_for_health(url: str, name: str, timeout: int = 120) -> None:
    print(f"Waiting for {name} health at {url}...")
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            response = requests.get(url, timeout=3)
            if response.status_code == 200:
                print(f"  {name} is healthy")
                return
        except requests.RequestException:
            pass
        time.sleep(2)
    raise RuntimeError(f"{name} did not become healthy at {url}")


def start_stack() -> None:
    result = run_command(
        ["docker", "compose", "-f", "infra/compose/docker-compose.yml", "up", "-d"]
    )
    if result.returncode != 0:
        result = run_command(
            ["podman", "compose", "-f", "infra/compose/docker-compose.yml", "up", "-d"]
        )
    if result.returncode != 0:
        print(result.stdout)
        print(result.stderr)
        raise RuntimeError("Failed to start the compose stack")


def container_runtime() -> str:
    for candidate in ("podman", "docker"):
        if shutil.which(candidate):
            return candidate
    raise RuntimeError("Neither podman nor docker is available to publish Kafka events")


def media_db_connect():
    try:
        return psycopg2.connect(**MEDIA_DB_CONFIG)
    except psycopg2.OperationalError as exc:
        raise RuntimeError(
            "Could not connect to phoenixseal_media; ensure the compose stack initialized"
            " the media database and media-service is running"
        ) from exc


def seed_membership(conversation_id: str, user_ids: list[str]) -> None:
    conn = media_db_connect()
    try:
        with conn.cursor() as cur:
            for user_id in user_ids:
                cur.execute(
                    "INSERT INTO conversation_member_ref (conversation_id, user_id)"
                    " VALUES (%s, %s) ON CONFLICT DO NOTHING",
                    (conversation_id, user_id),
                )
        conn.commit()
        print(f"Seeded conversation {conversation_id} membership")
    finally:
        conn.close()


def clear_membership(conversation_id: str) -> None:
    conn = media_db_connect()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "DELETE FROM conversation_member_ref WHERE conversation_id = %s",
                (conversation_id,),
            )
        conn.commit()
    finally:
        conn.close()


def attachment_count(conversation_id: str) -> int:
    conn = media_db_connect()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT count(*) FROM media_attachments WHERE conversation_id = %s",
                (conversation_id,),
            )
            return int(cur.fetchone()[0])
    finally:
        conn.close()


def attachment_row(media_id: str) -> dict | None:
    conn = media_db_connect()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT media_id, conversation_id, uploader_id, size_bytes, ciphertext_ref,"
                " status FROM media_attachments WHERE media_id = %s",
                (media_id,),
            )
            row = cur.fetchone()
            if row is None:
                return None
            return {
                "media_id": str(row[0]),
                "conversation_id": str(row[1]),
                "uploader_id": str(row[2]),
                "size_bytes": int(row[3]),
                "ciphertext_ref": row[4],
                "status": row[5],
            }
    finally:
        conn.close()


def backdate_pending_attachment(media_id: str, minutes: int = 5) -> None:
    conn = media_db_connect()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "UPDATE media_attachments SET created_at = now() - (%s * interval '1 minute')"
                " WHERE media_id = %s",
                (minutes, media_id),
            )
        conn.commit()
    finally:
        conn.close()


def expire_download_url_rows(media_id: str) -> None:
    conn = media_db_connect()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "UPDATE presigned_urls SET expires_at = now() - interval '1 minute'"
                " WHERE media_id = %s AND operation = 'DOWNLOAD'",
                (media_id,),
            )
        conn.commit()
    finally:
        conn.close()


def confirmed_ciphertext_refs() -> set[str]:
    conn = media_db_connect()
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT ciphertext_ref FROM media_attachments WHERE status = 'CONFIRMED'"
            )
            return {row[0] for row in cur.fetchall()}
    finally:
        conn.close()


def _sign(key: bytes, message: str) -> bytes:
    return hmac.new(key, message.encode("utf-8"), hashlib.sha256).digest()


def list_storage_keys(prefix: str = "media/") -> set[str]:
    """List object keys through an S3 ListObjectsV2 request signed with AWS SigV4."""
    endpoint = urlparse(MINIO_ENDPOINT)
    host = endpoint.netloc
    keys: set[str] = set()
    continuation_token: str | None = None
    while True:
        params = [("list-type", "2"), ("prefix", prefix)]
        if continuation_token:
            params.append(("continuation-token", continuation_token))
        params.sort(key=lambda item: item[0])
        canonical_query = "&".join(
            f"{quote(key, safe='-_.~')}={quote(value, safe='-_.~')}"
            for key, value in params
        )
        canonical_uri = f"/{MINIO_BUCKET}"
        now = datetime.now(timezone.utc)
        amz_date = now.strftime("%Y%m%dT%H%M%SZ")
        datestamp = now.strftime("%Y%m%d")
        payload_hash = hashlib.sha256(b"").hexdigest()
        canonical_headers = (
            f"host:{host}\n"
            f"x-amz-content-sha256:{payload_hash}\n"
            f"x-amz-date:{amz_date}\n"
        )
        signed_headers = "host;x-amz-content-sha256;x-amz-date"
        canonical_request = "\n".join(
            [
                "GET",
                canonical_uri,
                canonical_query,
                canonical_headers,
                signed_headers,
                payload_hash,
            ]
        )
        credential_scope = f"{datestamp}/{MINIO_REGION}/s3/aws4_request"
        string_to_sign = "\n".join(
            [
                "AWS4-HMAC-SHA256",
                amz_date,
                credential_scope,
                hashlib.sha256(canonical_request.encode("utf-8")).hexdigest(),
            ]
        )
        signing_key = _sign(
            ("AWS4" + MINIO_SECRET_KEY).encode("utf-8"), datestamp
        )
        signing_key = _sign(signing_key, MINIO_REGION)
        signing_key = _sign(signing_key, "s3")
        signing_key = _sign(signing_key, "aws4_request")
        signature = hmac.new(
            signing_key, string_to_sign.encode("utf-8"), hashlib.sha256
        ).hexdigest()
        authorization = (
            f"AWS4-HMAC-SHA256 Credential={MINIO_ACCESS_KEY}/{credential_scope},"
            f" SignedHeaders={signed_headers}, Signature={signature}"
        )
        response = requests.get(
            f"{MINIO_ENDPOINT}{canonical_uri}?{canonical_query}",
            headers={
                "x-amz-content-sha256": payload_hash,
                "x-amz-date": amz_date,
                "Authorization": authorization,
            },
            timeout=15,
        )
        if response.status_code != 200:
            raise RuntimeError(
                f"MinIO list-objects failed ({response.status_code}): {response.text[:300]}"
            )
        root = ET.fromstring(response.text)
        for item in root.findall(".//{*}Contents"):
            key_node = item.find("{*}Key")
            if key_node is not None and key_node.text:
                keys.add(key_node.text)
        truncated_node = root.find(".//{*}IsTruncated")
        if truncated_node is not None and truncated_node.text == "true":
            token_node = root.find(".//{*}NextContinuationToken")
            continuation_token = token_node.text if token_node is not None else None
            if not continuation_token:
                break
        else:
            break
    return keys


def request_upload_url(conversation_id: str, user_id: str, size_bytes: int) -> requests.Response:
    return requests.post(
        f"{MEDIA_SERVICE_URL}/api/v1/media/upload",
        headers={"X-User-Id": user_id},
        json={"conversationId": conversation_id, "sizeBytes": size_bytes},
        timeout=15,
    )


def problem_fields(body: dict) -> tuple:
    return (
        body.get("status"),
        body.get("type"),
        body.get("title"),
        body.get("code"),
        body.get("detail"),
    )


def publish_message_deleted(conversation_id: str, media_id: str, seq: int) -> None:
    runtime = container_runtime()
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    envelope = {
        "eventId": str(uuid.uuid4()),
        "type": "message.deleted",
        "version": 1,
        "occurredAt": now,
        "producer": "verify-media-flow",
        "correlationId": "verify-media-flow-" + uuid.uuid4().hex[:12],
        "conversationId": conversation_id,
        "payload": {
            "conversationId": conversation_id,
            "messageSeq": seq,
            "deletedAt": now,
            "reason": "RETENTION_EXPIRED",
            "mediaId": media_id,
        },
    }
    result = run_command(
        [
            runtime,
            "exec",
            "-i",
            REDPANDA_CONTAINER,
            "rpk",
            "topic",
            "produce",
            DELETED_TOPIC,
            "--brokers=localhost:9092",
        ],
        input_text=json.dumps(envelope) + "\n",
    )
    if result.returncode != 0:
        print(result.stdout)
        print(result.stderr)
        raise RuntimeError("Failed to publish message.deleted.v1 through Redpanda")


def prometheus_metrics() -> dict[str, float]:
    response = requests.get(f"{MEDIA_SERVICE_URL}/actuator/prometheus", timeout=10)
    response.raise_for_status()
    values: dict[str, float] = {}
    for line in response.text.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        if len(parts) < 2:
            continue
        name = parts[0].split("{")[0]
        try:
            values[name] = values.get(name, 0.0) + float(parts[1])
        except ValueError:
            continue
    return values


def assert_status(response: requests.Response, expected: int, label: str) -> None:
    if response.status_code != expected:
        raise AssertionError(
            f"{label}: expected HTTP {expected}, got {response.status_code}:"
            f" {response.text[:300]}"
        )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--start-stack", action="store_true")
    args = parser.parse_args()

    if args.start_stack:
        start_stack()
    wait_for_port("localhost", 5432, "Postgres")
    wait_for_port("localhost", 9092, "Redpanda")
    wait_for_port("localhost", 9000, "MinIO")
    wait_for_port("localhost", 8090, "Media Service")
    wait_for_health(f"{MEDIA_SERVICE_URL}/actuator/health", "Media Service")

    conversation_id = str(uuid.uuid4())
    uploader_id = str(uuid.uuid4())
    non_participant_id = str(uuid.uuid4())
    seq = 100

    seed_membership(conversation_id, [uploader_id])
    try:
        metrics_before = prometheus_metrics()

        # 1. Declared > 10 MiB is refused before any URL or metadata exists.
        oversize = request_upload_url(conversation_id, uploader_id, MAX_MEDIA_BYTES + 1)
        assert_status(oversize, 400, "oversize upload declaration")
        oversize_body = oversize.json()
        if oversize_body.get("code") != "validation-failed":
            raise AssertionError(f"oversize upload code was {oversize_body.get('code')}")
        errors = oversize_body.get("errors", [])
        if not errors or errors[0].get("pointer") != "/sizeBytes":
            raise AssertionError(f"oversize upload error pointer was {errors}")
        if attachment_count(conversation_id) != 0:
            raise AssertionError("oversize declaration stored an attachment row")
        print("PASS: declared oversize upload refused with nothing stored")

        # 2. Presigned upload, direct-to-storage PUT, confirm, registration.
        ciphertext = os.urandom(4096)
        upload = request_upload_url(conversation_id, uploader_id, len(ciphertext))
        assert_status(upload, 201, "upload URL issuance")
        upload_body = upload.json()
        media_id = upload_body["mediaId"]
        upload_url = upload_body["presignedUrl"]
        if upload_body.get("ttlSeconds") != UPLOAD_TTL_SECONDS:
            raise AssertionError(f"upload TTL was {upload_body.get('ttlSeconds')}")
        parsed_upload = urlparse(upload_url)
        if parsed_upload.netloc != urlparse(MINIO_ENDPOINT).netloc:
            raise AssertionError(f"upload URL host was {parsed_upload.netloc}, not MinIO")
        if f"/{MINIO_BUCKET}/media/pending/" not in parsed_upload.path:
            raise AssertionError(f"upload URL path was not scoped to pending blob: {upload_url}")
        if "X-Amz-Expires=120" not in parsed_upload.query:
            raise AssertionError(f"upload URL did not carry 120s expiry: {upload_url}")

        pending = attachment_row(media_id)
        if pending is None or pending["status"] != "PENDING":
            raise AssertionError(f"expected PENDING attachment after URL issuance: {pending}")
        if not pending["ciphertext_ref"].startswith("media/pending/"):
            raise AssertionError(f"pending key was {pending['ciphertext_ref']}")

        put = requests.put(upload_url, data=ciphertext, timeout=30)
        assert_status(put, 200, "direct-to-storage PUT")

        confirm = requests.post(
            f"{MEDIA_SERVICE_URL}/api/v1/media/{media_id}/confirm",
            headers={"X-User-Id": uploader_id},
            timeout=15,
        )
        assert_status(confirm, 200, "upload confirmation")
        confirm_body = confirm.json()
        if confirm_body.get("status") != "CONFIRMED" or not confirm_body.get("confirmed"):
            raise AssertionError(f"unexpected confirmation response: {confirm_body}")

        confirmed = attachment_row(media_id)
        if confirmed is None:
            raise AssertionError("confirmed attachment metadata was not stored")
        if confirmed["status"] != "CONFIRMED" or confirmed["size_bytes"] != len(ciphertext):
            raise AssertionError(f"unexpected confirmed metadata: {confirmed}")
        if confirmed["conversation_id"] != conversation_id:
            raise AssertionError(f"conversation mismatch: {confirmed}")
        if confirmed["uploader_id"] != uploader_id:
            raise AssertionError(f"uploader mismatch: {confirmed}")
        if confirmed["ciphertext_ref"] != f"media/{media_id}.dat":
            raise AssertionError(f"confirmed key was {confirmed['ciphertext_ref']}")
        keys_after_confirm = list_storage_keys("media/")
        if confirmed["ciphertext_ref"] not in keys_after_confirm:
            raise AssertionError("confirmed blob missing from MinIO")
        if pending["ciphertext_ref"] in keys_after_confirm:
            raise AssertionError("pending blob remained after confirm")
        print("PASS: opaque upload stored directly and registered confirmed metadata")

        # Internal metadata lookup used by message-service registration checks.
        internal = requests.get(
            f"{MEDIA_SERVICE_URL}/internal/media/{media_id}",
            headers={"X-Internal-Requester": "verify-media-flow"},
            timeout=10,
        )
        assert_status(internal, 200, "internal metadata lookup")
        internal_body = internal.json()
        if internal_body.get("conversationId") != conversation_id:
            raise AssertionError(f"internal metadata mismatch: {internal_body}")
        no_requester = requests.get(
            f"{MEDIA_SERVICE_URL}/internal/media/{media_id}", timeout=10
        )
        assert_status(no_requester, 400, "internal metadata without requester")
        print("PASS: internal metadata seam returns confirmed attachment details")

        # 3. Participant download returns opaque bytes; non-participant gets same 404.
        download = requests.get(
            f"{MEDIA_SERVICE_URL}/api/v1/media/{media_id}",
            headers={"X-User-Id": uploader_id},
            timeout=15,
        )
        assert_status(download, 200, "participant download URL")
        download_body = download.json()
        download_url = download_body["presignedUrl"]
        if download_body.get("ttlSeconds") != DOWNLOAD_TTL_SECONDS:
            raise AssertionError(f"download TTL was {download_body.get('ttlSeconds')}")
        parsed_download = urlparse(download_url)
        if parsed_download.netloc != urlparse(MINIO_ENDPOINT).netloc:
            raise AssertionError(f"download URL host was {parsed_download.netloc}, not MinIO")
        if "X-Amz-Expires=60" not in parsed_download.query:
            raise AssertionError(f"download URL did not carry 60s expiry: {download_url}")

        fetched = requests.get(download_url, timeout=30)
        assert_status(fetched, 200, "direct-from-storage GET")
        if fetched.content != ciphertext:
            raise AssertionError("downloaded opaque bytes differed from uploaded ciphertext")

        non_participant = requests.get(
            f"{MEDIA_SERVICE_URL}/api/v1/media/{media_id}",
            headers={"X-User-Id": non_participant_id},
            timeout=10,
        )
        unknown = requests.get(
            f"{MEDIA_SERVICE_URL}/api/v1/media/{uuid.uuid4()}",
            headers={"X-User-Id": uploader_id},
            timeout=10,
        )
        assert_status(non_participant, 404, "non-participant download")
        assert_status(unknown, 404, "unknown media download")
        if problem_fields(non_participant.json()) != problem_fields(unknown.json()):
            raise AssertionError(
                "non-participant 404 was distinguishable from unknown media:"
                f" {non_participant.text} vs {unknown.text}"
            )
        print("PASS: participant fetched opaque bytes; non-participant 404 matches unknown")

        # Expired-URL observation: mark the stored download URL expired, then request a fresh
        # one. The fresh URL must succeed and later downloads still match the stored ciphertext.
        expire_download_url_rows(media_id)
        fresh_download = requests.get(
            f"{MEDIA_SERVICE_URL}/api/v1/media/{media_id}",
            headers={"X-User-Id": uploader_id},
            timeout=15,
        )
        assert_status(fresh_download, 200, "fresh download URL after expiry")
        fresh_url = fresh_download.json()["presignedUrl"]
        fresh_fetch = requests.get(fresh_url, timeout=30)
        assert_status(fresh_fetch, 200, "fresh presigned URL GET")
        if fresh_fetch.content != ciphertext:
            raise AssertionError("fresh presigned URL returned different bytes")

        # Out-of-scope/tampered URL fails at storage and does not disturb a fresh URL.
        tampered_url = upload_url.replace(f"media/pending/{media_id}.dat", "media/other.dat")
        tampered = requests.get(tampered_url, timeout=15)
        if tampered.status_code not in (400, 403):
            raise AssertionError(
                f"tampered out-of-scope URL was not refused by storage: {tampered.status_code}"
            )
        print("PASS: expired observation and out-of-scope URL handled; fresh URL succeeded")

        # 4. Abandoned upload counts in the abandoned-upload GC gauge and can be deleted.
        abandoned_bytes = os.urandom(512)
        abandoned = request_upload_url(conversation_id, uploader_id, len(abandoned_bytes))
        assert_status(abandoned, 201, "abandoned upload URL issuance")
        abandoned_body = abandoned.json()
        abandoned_media_id = abandoned_body["mediaId"]
        abandoned_key = f"media/pending/{abandoned_media_id}.dat"
        assert_status(
            requests.put(abandoned_body["presignedUrl"], data=abandoned_bytes, timeout=30),
            200,
            "abandoned upload PUT",
        )
        backdate_pending_attachment(abandoned_media_id)
        gauge_before_cleanup = prometheus_metrics().get(
            "media_abandoned_upload_gc_count", 0.0
        )
        if gauge_before_cleanup < 1.0:
            raise AssertionError(
                "abandoned upload gauge did not count the stale pending attachment:"
                f" {gauge_before_cleanup}"
            )
        deletion = requests.delete(
            f"{MEDIA_SERVICE_URL}/internal/media/{abandoned_media_id}",
            headers={"X-Internal-Requester": "verify-media-flow"},
            timeout=15,
        )
        assert_status(deletion, 204, "abandoned upload cleanup deletion")
        if attachment_row(abandoned_media_id) is not None:
            raise AssertionError("abandoned attachment metadata survived deletion")
        if abandoned_key in list_storage_keys("media/pending/"):
            raise AssertionError("abandoned pending blob survived deletion")
        print("PASS: abandoned upload counted in GC gauge and was removed idempotently")

        # 5. Deletion linkage via message.deleted.v1 removes blob + metadata idempotently.
        publish_message_deleted(conversation_id, media_id, seq)
        deadline = time.time() + 45
        while time.time() < deadline:
            if (
                attachment_row(media_id) is None
                and confirmed["ciphertext_ref"] not in list_storage_keys("media/")
            ):
                break
            time.sleep(1)
        if attachment_row(media_id) is not None:
            raise AssertionError("message.deleted.v1 did not remove attachment metadata")
        if confirmed["ciphertext_ref"] in list_storage_keys("media/"):
            raise AssertionError("message.deleted.v1 did not remove stored blob")

        after_delete = requests.get(
            f"{MEDIA_SERVICE_URL}/api/v1/media/{media_id}",
            headers={"X-User-Id": uploader_id},
            timeout=10,
        )
        assert_status(after_delete, 404, "download after deletion linkage")
        if after_delete.json().get("code") != "not-found":
            raise AssertionError(f"unexpected after-delete problem: {after_delete.text}")

        publish_message_deleted(conversation_id, media_id, seq)
        time.sleep(3)
        for _ in range(2):
            repeat_delete = requests.delete(
                f"{MEDIA_SERVICE_URL}/internal/media/{media_id}",
                headers={"X-Internal-Requester": "verify-media-flow"},
                timeout=10,
            )
            assert_status(repeat_delete, 204, "repeat idempotent deletion")
        print("PASS: message.deleted.v1 and repeat deletions removed media idempotently")

        # 6. Orphan sweep: zero confirmed blobs without metadata and metadata without blobs.
        storage_keys = list_storage_keys("media/")
        confirmed_blobs = {
            key for key in storage_keys if not key.startswith("media/pending/")
        }
        metadata_refs = confirmed_ciphertext_refs()
        blobs_without_metadata = confirmed_blobs - metadata_refs
        metadata_without_blobs = metadata_refs - confirmed_blobs
        if blobs_without_metadata or metadata_without_blobs:
            raise AssertionError(
                "orphan sweep failed: blobs_without_metadata="
                f"{sorted(blobs_without_metadata)} metadata_without_blobs="
                f"{sorted(metadata_without_blobs)}"
            )
        print("PASS: orphan sweep found zero blobs without metadata and zero metadata without blobs")

        # 7. Media-flow metrics are readable and advanced consistently.
        metrics_after = prometheus_metrics()
        missing = [name for name in EXPECTED_METRICS if name not in metrics_after]
        if missing:
            raise AssertionError(f"missing Prometheus metrics: {missing}")
        expectations = [
            ("media_urls_issued_total", 2.0),
            ("media_urls_confirmed_total", 1.0),
            ("media_oversize_refused_total", 1.0),
            ("media_expired_url_failures_total", 1.0),
            ("media_downloads_issued_total", 2.0),
            ("media_downloads_served_total", 2.0),
        ]
        for name, delta in expectations:
            before = metrics_before.get(name, 0.0)
            after = metrics_after[name]
            if after < before + delta:
                raise AssertionError(
                    f"metric {name} advanced from {before} to {after}, expected +{delta}"
                )
        print("PASS: media-flow Prometheus counters readable and consistent")
        print(f"  media_abandoned_upload_gc_count observed: {gauge_before_cleanup}")

        print("All media flow verification checks passed.")
        return 0
    finally:
        clear_membership(conversation_id)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:  # noqa: BLE001 - verification script reports failure cleanly
        print(f"FAIL: {exc}")
        sys.exit(1)
