#!/usr/bin/env python3
"""Verify presence heartbeat latency on the local stack.

This script:
1. Assumes the docker-compose stack is running (or starts it)
2. Authenticates with Keycloak to get a user token
3. Creates/uses a test device for the user
4. Sends heartbeat requests via the gateway
5. Measures latency from Prometheus metrics
6. Reports p50, p95, p99 latency statistics

Usage:
    python scripts/verify-heartbeat-latency.py [--start-stack] [--num-requests N] [--output-json]
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
import uuid
from dataclasses import dataclass
from typing import Any

import requests
import psycopg2

# Windows consoles default to legacy code pages (e.g. cp1252) that cannot encode
# the check marks printed by the verification summary.
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")
from psycopg2.extras import RealDictCursor


# Configuration
# Measured endpoints use 127.0.0.1 (not "localhost") so Windows clients skip the
# ~2s IPv6 ::1 connect timeout before falling back to IPv4. Keycloak keeps
# "localhost" because the gateway validates the token issuer, which Keycloak
# derives from the request host.
KEYCLOAK_URL = "http://localhost:8088"
GATEWAY_URL = "http://127.0.0.1:8080"
PRESENCE_URL = "http://127.0.0.1:8083"
USER_SERVICE_URL = "http://127.0.0.1:8082"
PROMETHEUS_URL = "http://127.0.0.1:8083/actuator/prometheus"

# Keycloak config
REALM = "phoenixseal"
CLIENT_ID = "phoenixseal-gateway"
CLIENT_SECRET = "gateway-secret-change-in-production"
TEST_USER = "alice"
TEST_PASSWORD = "password"

# Database config
USER_DB_CONFIG = {
    "host": "127.0.0.1",
    "port": 5432,
    "database": "phoenixseal_user",
    "user": "phoenixseal",
    "password": "phoenixseal",
}

# Keep-alive session: per-request TCP connects through the container runtime's
# port forwarding add tens of ms on Windows and would skew the latency targets.
http_session = requests.Session()


@dataclass
class LatencyStats:
    count: int
    p50_ms: float
    p95_ms: float
    p99_ms: float
    min_ms: float
    max_ms: float
    avg_ms: float


def run_command(cmd: list[str], cwd: str | None = None) -> subprocess.CompletedProcess:
    """Run a command and return the result."""
    return subprocess.run(cmd, cwd=cwd, capture_output=True, text=True)


def wait_for_service(url: str, name: str, timeout: int = 120) -> bool:
    """Wait for a service to be healthy."""
    print(f"Waiting for {name} at {url}...")
    start = time.time()
    while time.time() - start < timeout:
        try:
            resp = requests.get(url, timeout=5)
            if resp.status_code == 200:
                print(f"  {name} is ready!")
                return True
        except Exception:
            pass
        time.sleep(2)
    print(f"  ERROR: {name} did not become ready in time")
    return False


def get_keycloak_token() -> str:
    """Get access token from Keycloak using password grant."""
    token_url = f"{KEYCLOAK_URL}/realms/{REALM}/protocol/openid-connect/token"
    data = {
        "grant_type": "password",
        "client_id": CLIENT_ID,
        "client_secret": CLIENT_SECRET,
        "username": TEST_USER,
        "password": TEST_PASSWORD,
        "scope": "openid profile email",
    }
    headers = {"Content-Type": "application/x-www-form-urlencoded"}

    resp = requests.post(token_url, data=data, headers=headers, timeout=10)
    resp.raise_for_status()
    return resp.json()["access_token"]


def get_user_id(token: str) -> str:
    """Get the current user ID from the gateway."""
    resp = requests.get(
        f"{GATEWAY_URL}/api/v1/me",
        headers={"Authorization": f"Bearer {token}"},
        timeout=10,
    )
    resp.raise_for_status()
    return resp.json()["userId"]


def create_test_device(user_id: str) -> str:
    """Create a test device in the user-service database."""
    device_id = str(uuid.uuid4())
    conn = psycopg2.connect(**USER_DB_CONFIG, cursor_factory=RealDictCursor)
    try:
        with conn.cursor() as cur:
            cur.execute(
                """
                INSERT INTO devices (device_id, user_id, device_name, platform, created_at, updated_at)
                VALUES (%s, %s, %s, %s, NOW(), NOW())
                ON CONFLICT (device_id) DO NOTHING
                """,
                (device_id, user_id, "Test Device", "test"),
            )
            conn.commit()
            print(f"Created test device: {device_id} for user: {user_id}")
    finally:
        conn.close()
    return device_id


def send_heartbeat(token: str, device_id: str, ttl_seconds: int = 60) -> float:
    """Send a heartbeat request and return the response time in milliseconds."""
    url = f"{GATEWAY_URL}/api/v1/devices/{device_id}/heartbeat"
    headers = {
        "Authorization": f"Bearer {token}",
        "Content-Type": "application/json",
    }
    payload = {"ttlSeconds": ttl_seconds}

    start = time.perf_counter()
    resp = http_session.put(url, headers=headers, json=payload, timeout=10)
    elapsed_ms = (time.perf_counter() - start) * 1000

    if resp.status_code != 204:
        print(f"  Heartbeat failed: {resp.status_code} - {resp.text}")
        return -1

    return elapsed_ms


def fetch_prometheus_metrics() -> dict[str, float]:
    """Fetch and parse Prometheus metrics for heartbeat latency."""
    resp = requests.get(PROMETHEUS_URL, timeout=10)
    resp.raise_for_status()

    metrics = {}
    for line in resp.text.split("\n"):
        line = line.strip()
        if not line or line.startswith("#"):
            continue

        # Parse Prometheus format: metric_name{labels} value
        if "phoenixseal_presence_heartbeat_latency" in line:
            parts = line.split()
            if len(parts) >= 2:
                metric_part = parts[0]
                value = float(parts[1])

                # Extract quantile from labels
                if "quantile=" in metric_part:
                    quantile_str = metric_part.split('quantile="')[1].split('"')[0]
                    metrics[f"latency_p{quantile_str.replace('.', '')}"] = value * 1000  # Convert to ms
                elif "_count" in metric_part:
                    metrics["latency_count"] = value
                elif "_sum" in metric_part:
                    metrics["latency_sum"] = value * 1000  # Convert to ms

        if "phoenixseal_presence_heartbeat_processing" in line:
            parts = line.split()
            if len(parts) >= 2:
                metric_part = parts[0]
                value = float(parts[1])

                if "quantile=" in metric_part:
                    quantile_str = metric_part.split('quantile="')[1].split('"')[0]
                    metrics[f"processing_p{quantile_str.replace('.', '')}"] = value * 1000
                elif "_count" in metric_part:
                    metrics["processing_count"] = value
                elif "_sum" in metric_part:
                    metrics["processing_sum"] = value * 1000

        if "phoenixseal_presence_heartbeat_requests_total" in line:
            parts = line.split()
            if len(parts) >= 2:
                metric_part = parts[0]
                value = float(parts[1])
                if 'status="success"' in metric_part:
                    metrics["requests_success"] = value
                elif 'status="error"' in metric_part:
                    metrics["requests_error"] = value

        if "phoenixseal_presence_heartbeat_errors_total" in line:
            parts = line.split()
            if len(parts) >= 2:
                metric_part = parts[0]
                value = float(parts[1])
                if "reason=" in metric_part:
                    reason = metric_part.split('reason="')[1].split('"')[0]
                    metrics[f"errors_{reason}"] = value

    return metrics


def parse_latency_stats(metrics: dict[str, float]) -> LatencyStats | None:
    """Parse latency statistics from Prometheus metrics."""
    # Check if we have the required metrics
    count = metrics.get("latency_count", 0)
    if count == 0:
        return None

    # Calculate from sum and count if quantiles not available
    sum_ms = metrics.get("latency_sum", 0)
    avg_ms = sum_ms / count if count > 0 else 0

    p50 = metrics.get("latency_p50", 0)
    p95 = metrics.get("latency_p95", 0)
    p99 = metrics.get("latency_p99", 0)

    return LatencyStats(
        count=int(count),
        p50_ms=p50,
        p95_ms=p95,
        p99_ms=p99,
        min_ms=0,  # Not available from Prometheus
        max_ms=0,  # Not available from Prometheus
        avg_ms=avg_ms,
    )


def start_stack() -> bool:
    """Start the docker-compose stack."""
    print("Starting docker-compose stack...")
    compose_file = os.path.join(os.path.dirname(__file__), "..", "infra", "compose", "docker-compose.yml")
    result = run_command(["docker-compose", "-f", compose_file, "up", "-d"])
    if result.returncode != 0:
        print(f"Failed to start stack: {result.stderr}")
        return False
    print("Stack started, waiting for services...")
    return True


def stop_stack() -> None:
    """Stop the docker-compose stack."""
    print("Stopping docker-compose stack...")
    compose_file = os.path.join(os.path.dirname(__file__), "..", "infra", "compose", "docker-compose.yml")
    run_command(["docker-compose", "-f", compose_file, "down"])


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify heartbeat latency on local stack")
    parser.add_argument("--start-stack", action="store_true", help="Start docker-compose stack first")
    parser.add_argument("--stop-stack", action="store_true", help="Stop docker-compose stack after")
    parser.add_argument("--num-requests", type=int, default=100, help="Number of heartbeat requests to send")
    parser.add_argument("--warmup", type=int, default=10, help="Number of warmup requests")
    parser.add_argument("--output-json", action="store_true", help="Output results as JSON")
    args = parser.parse_args()

    script_dir = os.path.dirname(os.path.abspath(__file__))
    repo_root = os.path.join(script_dir, "..")

    if args.start_stack:
        if not start_stack():
            return 1

    try:
        # Wait for services
        # Keycloak 26 serves /health on its management port, which the compose stack
        # does not map; the realm's OIDC discovery document is the readiness probe.
        if not wait_for_service(
            f"{KEYCLOAK_URL}/realms/{REALM}/.well-known/openid-configuration", "Keycloak"
        ):
            return 1
        if not wait_for_service(f"{GATEWAY_URL}/actuator/health", "Gateway"):
            return 1
        if not wait_for_service(f"{PRESENCE_URL}/actuator/health", "Presence Service"):
            return 1
        if not wait_for_service(f"{USER_SERVICE_URL}/actuator/health", "User Service"):
            return 1

        # Get token
        print("\nAuthenticating with Keycloak...")
        token = get_keycloak_token()
        print("  Got access token")

        # Get user ID
        user_id = get_user_id(token)
        print(f"  User ID: {user_id}")

        # Create test device
        device_id = create_test_device(user_id)
        print(f"  Device ID: {device_id}")

        # Warmup requests
        print(f"\nSending {args.warmup} warmup requests...")
        for i in range(args.warmup):
            elapsed = send_heartbeat(token, device_id)
            if elapsed < 0:
                print("  ERROR: Warmup request failed")
                return 1
            if (i + 1) % 5 == 0:
                print(f"  Completed {i + 1} warmup requests")

        # Measured requests
        print(f"\nSending {args.num_requests} measured requests...")
        latencies = []
        for i in range(args.num_requests):
            elapsed = send_heartbeat(token, device_id)
            if elapsed < 0:
                print("  ERROR: Measured request failed")
                return 1
            latencies.append(elapsed)
            if (i + 1) % 20 == 0:
                print(f"  Completed {i + 1} requests")

        # Fetch Prometheus metrics
        print("\nFetching Prometheus metrics...")
        time.sleep(2)  # Give metrics time to update
        metrics = fetch_prometheus_metrics()

        # Calculate client-side stats
        latencies.sort()
        count = len(latencies)
        p50_idx = int(count * 0.5)
        p95_idx = int(count * 0.95)
        p99_idx = int(count * 0.99)

        client_stats = {
            "count": count,
            "p50_ms": latencies[p50_idx] if p50_idx < count else 0,
            "p95_ms": latencies[p95_idx] if p95_idx < count else 0,
            "p99_ms": latencies[p99_idx] if p99_idx < count else 0,
            "min_ms": latencies[0] if latencies else 0,
            "max_ms": latencies[-1] if latencies else 0,
            "avg_ms": sum(latencies) / count if count > 0 else 0,
        }

        # Parse server-side stats from Prometheus
        server_stats = parse_latency_stats(metrics)

        # Output results
        if args.output_json:
            result = {
                "client_side": client_stats,
                "server_side": {
                    "count": server_stats.count,
                    "p50_ms": server_stats.p50_ms,
                    "p95_ms": server_stats.p95_ms,
                    "p99_ms": server_stats.p99_ms,
                    "avg_ms": server_stats.avg_ms,
                } if server_stats else None,
                "raw_metrics": metrics,
                "test_config": {
                    "num_requests": args.num_requests,
                    "warmup_requests": args.warmup,
                    "device_id": device_id,
                    "user_id": user_id,
                },
            }
            print(json.dumps(result, indent=2))
        else:
            print("\n" + "=" * 60)
            print("HEARTBEAT LATENCY VERIFICATION RESULTS")
            print("=" * 60)

            print("\nClient-side (end-to-end via Gateway):")
            print(f"  Count:    {client_stats['count']}")
            print(f"  Min:      {client_stats['min_ms']:.2f} ms")
            print(f"  Max:      {client_stats['max_ms']:.2f} ms")
            print(f"  Avg:      {client_stats['avg_ms']:.2f} ms")
            print(f"  p50:      {client_stats['p50_ms']:.2f} ms")
            print(f"  p95:      {client_stats['p95_ms']:.2f} ms")
            print(f"  p99:      {client_stats['p99_ms']:.2f} ms")

            if server_stats:
                print("\nServer-side (Presence Service internal):")
                print(f"  Count:    {server_stats.count}")
                print(f"  Avg:      {server_stats.avg_ms:.2f} ms")
                print(f"  p50:      {server_stats.p50_ms:.2f} ms")
                print(f"  p95:      {server_stats.p95_ms:.2f} ms")
                print(f"  p99:      {server_stats.p99_ms:.2f} ms")

            print("\nRaw Prometheus metrics:")
            for key, value in sorted(metrics.items()):
                print(f"  {key}: {value}")

            # Check against targets
            print("\n" + "-" * 60)
            print("TARGET VERIFICATION:")
            print("-" * 60)
            target_p99 = 100  # ms - example target
            if client_stats['p99_ms'] < target_p99:
                print(f"  ✓ p99 latency ({client_stats['p99_ms']:.2f} ms) < {target_p99} ms target")
            else:
                print(f"  ✗ p99 latency ({client_stats['p99_ms']:.2f} ms) >= {target_p99} ms target")

            target_p50 = 50  # ms
            if client_stats['p50_ms'] < target_p50:
                print(f"  ✓ p50 latency ({client_stats['p50_ms']:.2f} ms) < {target_p50} ms target")
            else:
                print(f"  ✗ p50 latency ({client_stats['p50_ms']:.2f} ms) >= {target_p50} ms target")

        return 0

    except Exception as e:
        print(f"ERROR: {e}")
        import traceback
        traceback.print_exc()
        return 1
    finally:
        if args.stop_stack:
            stop_stack()


if __name__ == "__main__":
    sys.exit(main())