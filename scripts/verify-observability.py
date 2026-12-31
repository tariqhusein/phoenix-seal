#!/usr/bin/env python3
"""End-to-end verification of PhoenixSeal service observability.

Checks, against the local compose stack:
1. Actuator health/probes/metrics/Prometheus exposure and env/configprops denial
   for all eight compose services.
2. OTel trace propagation from the gateway to user-service with a known
   ``traceparent``, queried back from Jaeger.
3. Structured JSON request logs carrying matching ``traceId``/``spanId`` for
   both services.
4. Loki log correlation by ``traceId`` across services.
5. Prometheus scrape targets UP, B-1/B-5 rules loaded, and synthetic rule tests
   passing via promtool.
6. Grafana provisioning of Prometheus/Loki datasources and the overview
   dashboard.

Usage:
    python scripts/verify-observability.py [--start-stack] [--stop-stack]
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import time
import uuid
from typing import Any
from urllib.parse import urlencode

import requests

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")


KEYCLOAK_URL = "http://localhost:8088"
GATEWAY_URL = "http://127.0.0.1:8080"
JAEGER_URL = "http://127.0.0.1:16686"
LOKI_URL = "http://127.0.0.1:3100"
PROMETHEUS_URL = "http://127.0.0.1:9090"
GRAFANA_URL = "http://127.0.0.1:3000"

REALM = "phoenixseal"
CLIENT_ID = "phoenixseal-gateway"
CLIENT_SECRET = "gateway-secret-change-in-production"
TEST_USER = "alice"
TEST_PASSWORD = "password"

GRAFANA_USER = os.environ.get("GRAFANA_ADMIN_USER", "admin")
GRAFANA_PASSWORD = os.environ.get("GRAFANA_ADMIN_PASSWORD", "admin")

SERVICES = [
    ("gateway", 8080),
    ("key-service", 8081),
    ("user-service", 8082),
    ("presence-service", 8083),
    ("message-service", 8084),
    ("conversation-service", 8085),
    ("retention-worker", 8087),
    ("media-service", 8090),
]

REQUIRED_METRICS = {
    "jvm.memory.used",
    "jvm.threads.live",
    "http.server.requests",
    "process.uptime",
}

REQUIRED_LOG_KEYS = {"timestamp", "level", "logger", "message", "traceId", "spanId"}

http_session = requests.Session()

failures: list[str] = []


def check(condition: bool, message: str) -> bool:
    """Record and print a verification check."""
    if condition:
        print(f"  [PASS] {message}")
    else:
        print(f"  [FAIL] {message}")
        failures.append(message)
    return condition


def wait_for_http(url: str, name: str, timeout: int = 180) -> bool:
    """Wait until a GET to URL responds with HTTP 200."""
    print(f"Waiting for {name} at {url}...")
    start = time.time()
    while time.time() - start < timeout:
        try:
            resp = requests.get(url, timeout=5)
            if resp.status_code == 200:
                print(f"  {name} is ready")
                return True
        except Exception:
            pass
        time.sleep(2)
    print(f"  ERROR: {name} did not become ready within {timeout}s")
    return False


def detect_compose() -> list[str] | None:
    """Detect the available compose command, preferring podman compose."""
    candidates: list[list[str]] = []
    if shutil.which("podman"):
        candidates.append(["podman", "compose"])
    if shutil.which("docker"):
        candidates.append(["docker", "compose"])
    if shutil.which("docker-compose"):
        candidates.append(["docker-compose"])
    for candidate in candidates:
        try:
            result = subprocess.run(candidate + ["version"], capture_output=True, text=True)
            if result.returncode == 0:
                return candidate
        except Exception:
            continue
    return None


def compose_file_path() -> str:
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    return os.path.join(repo_root, "infra", "compose", "docker-compose.yml")


def run_compose(compose_cmd: list[str], args: list[str], timeout: int = 1800) -> subprocess.CompletedProcess:
    """Run a compose subcommand against the local compose file."""
    cmd = compose_cmd + ["-f", compose_file_path()] + args
    print(f"Running: {' '.join(cmd)}")
    return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)


def start_stack(compose_cmd: list[str]) -> bool:
    """Start the compose stack, rebuilding images to include current code."""
    print("Starting compose stack with --build...")
    try:
        result = run_compose(compose_cmd, ["up", "-d", "--build"])
    except Exception as exc:
        print(f"Failed to start stack: {exc}")
        return False
    if result.returncode != 0:
        print(f"Failed to start stack:\n{result.stdout}\n{result.stderr}")
        return False
    print("Stack started, waiting for services...")
    return True


def stop_stack(compose_cmd: list[str]) -> None:
    """Stop the compose stack."""
    print("Stopping compose stack...")
    run_compose(compose_cmd, ["down"], timeout=300)


def get_keycloak_token() -> str:
    """Get an access token for the test user via password grant."""
    token_url = f"{KEYCLOAK_URL}/realms/{REALM}/protocol/openid-connect/token"
    data = {
        "grant_type": "password",
        "client_id": CLIENT_ID,
        "client_secret": CLIENT_SECRET,
        "username": TEST_USER,
        "password": TEST_PASSWORD,
        "scope": "openid profile email",
    }
    resp = requests.post(
        token_url,
        data=data,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        timeout=10,
    )
    resp.raise_for_status()
    return resp.json()["access_token"]


def verify_actuators() -> None:
    """Verify actuator endpoints for all eight services."""
    print("\n== Actuator checks ==")
    for service, port in SERVICES:
        base = f"http://127.0.0.1:{port}"
        print(f"- {service} ({base})")
        try:
            health = requests.get(f"{base}/actuator/health", timeout=10)
            try:
                health_json = health.json()
            except Exception:
                health_json = {}
            check(health.status_code == 200, f"{service} /actuator/health returns 200")
            check(health_json.get("status") == "UP", f"{service} health status is UP")
            check("components" not in health_json, f"{service} health hides component details")

            liveness = requests.get(f"{base}/actuator/health/liveness", timeout=10)
            check(liveness.status_code == 200 and liveness.json().get("status") == "UP", f"{service} liveness is UP")

            readiness = requests.get(f"{base}/actuator/health/readiness", timeout=10)
            check(readiness.status_code == 200 and readiness.json().get("status") == "UP", f"{service} readiness is UP")

            metrics = requests.get(f"{base}/actuator/metrics", timeout=10)
            names = set(metrics.json().get("names", [])) if metrics.status_code == 200 else set()
            missing = sorted(REQUIRED_METRICS - names)
            check(metrics.status_code == 200 and not missing, f"{service} /actuator/metrics lists required metrics {missing or ''}")

            prom = requests.get(f"{base}/actuator/prometheus", timeout=10)
            prom_text = prom.text
            prom_ok = (
                prom.status_code == 200
                and "text/plain" in prom.headers.get("content-type", "")
                and "jvm_" in prom_text
                and "http_server_requests_" in prom_text
                and "process_" in prom_text
            )
            check(prom_ok, f"{service} /actuator/prometheus is Prometheus text output")

            env = requests.get(f"{base}/actuator/env", timeout=10)
            check(env.status_code == 404, f"{service} /actuator/env returns 404")
            configprops = requests.get(f"{base}/actuator/configprops", timeout=10)
            check(configprops.status_code == 404, f"{service} /actuator/configprops returns 404")
        except Exception as exc:
            check(False, f"{service} actuator checks failed: {exc}")


def verify_trace_and_logs(compose_cmd: list[str]) -> None:
    """Send a gateway->user-service request and verify trace/log correlation."""
    print("\n== Trace, JSON log, and Loki correlation checks ==")
    token = get_keycloak_token()
    trace_id = uuid.uuid4().hex
    parent_span_id = os.urandom(8).hex()
    traceparent = f"00-{trace_id}-{parent_span_id}-01"

    resp = http_session.get(
        f"{GATEWAY_URL}/api/v1/me",
        headers={
            "Authorization": f"Bearer {token}",
            "traceparent": traceparent,
        },
        timeout=15,
    )
    check(resp.status_code == 200, f"gateway GET /api/v1/me with traceparent returns 200 (got {resp.status_code})")
    if resp.status_code != 200:
        return

    # Jaeger v3 API: retry until the trace is queryable and contains both services.
    print(f"Querying Jaeger for trace {trace_id}...")
    service_names: set[str] = set()
    has_child_reference = False
    jaeger_ok = False
    deadline = time.time() + 60
    while time.time() < deadline:
        try:
            jresp = requests.get(f"{JAEGER_URL}/api/v3/traces/{trace_id}", timeout=10)
            if jresp.status_code == 200:
                resource_spans = jresp.json().get("result", {}).get("resourceSpans") or []
                names: set[str] = set()
                spans: list[dict[str, Any]] = []
                for resource_span in resource_spans:
                    resource = resource_span.get("resource") or {}
                    for attr in resource.get("attributes") or []:
                        if attr.get("key") == "service.name":
                            value = attr.get("value") or {}
                            if value.get("stringValue"):
                                names.add(value["stringValue"])
                    for scope_span in resource_span.get("scopeSpans") or []:
                        spans.extend(scope_span.get("spans") or [])
                span_ids = {s.get("spanId") for s in spans if s.get("spanId")}
                has_child_reference = any(
                    s.get("parentSpanId") in span_ids
                    for s in spans
                    if s.get("parentSpanId")
                )
                service_names = names
                if len(names) >= 2:
                    jaeger_ok = True
                    break
        except Exception:
            pass
        time.sleep(2)

    check(jaeger_ok, f"Jaeger has spans from 2+ services under one trace id (services={sorted(service_names)})")
    check("gateway" in service_names and "user-service" in service_names, "Jaeger trace includes gateway and user-service spans")
    check(has_child_reference, "Jaeger spans include parent/child references")

    # JSON logs via compose logs.
    print("Checking JSON logs from gateway and user-service...")
    log_services_with_trace: set[str] = set()
    for service in ("gateway", "user-service"):
        try:
            result = run_compose(
                compose_cmd,
                ["logs", "--no-color", "--tail", "5000", service],
                timeout=120,
            )
        except Exception as exc:
            check(False, f"{service} logs could not be read: {exc}")
            continue
        for line in (result.stdout or "").splitlines():
            if "{" not in line:
                continue
            candidate = line[line.index("{"):].strip()
            try:
                obj = json.loads(candidate)
            except Exception:
                continue
            if not isinstance(obj, dict):
                continue
            if obj.get("traceId") == trace_id and obj.get("spanId"):
                if REQUIRED_LOG_KEYS.issubset(obj.keys()):
                    log_services_with_trace.add(service)
                break
    check(
        len(log_services_with_trace) >= 2,
        f"JSON request logs carry traceId/spanId for 2+ services (found={sorted(log_services_with_trace)})",
    )

    # Loki query by traceId.
    print("Querying Loki by traceId...")
    loki_apps: set[str] = set()
    deadline = time.time() + 60
    while time.time() < deadline:
        try:
            now_ns = time.time_ns()
            params = {
                "query": f'{{app=~".+"}} |= "{trace_id}"',
                "start": str(now_ns - 15 * 60 * 1_000_000_000),
                "end": str(now_ns),
                "limit": "200",
                "direction": "backward",
            }
            lresp = requests.get(
                f"{LOKI_URL}/loki/api/v1/query_range?{urlencode(params)}",
                timeout=10,
            )
            if lresp.status_code == 200:
                result = lresp.json().get("data", {}).get("result", [])
                for stream in result:
                    app = (stream.get("stream") or {}).get("app", "")
                    values = stream.get("values") or []
                    if app and any(trace_id in str(entry) for entry in values):
                        loki_apps.add(app)
                if len(loki_apps) >= 2:
                    break
        except Exception:
            pass
        time.sleep(2)
    check(len(loki_apps) >= 2, f"Loki returns traceId entries from 2+ services (found={sorted(loki_apps)})")


def verify_prometheus_and_grafana() -> None:
    """Verify Prometheus targets/rules and Grafana provisioning."""
    print("\n== Prometheus checks ==")
    expected_jobs = {service for service, _ in SERVICES}
    up_jobs: set[str] = set()
    deadline = time.time() + 120
    while time.time() < deadline:
        try:
            tResp = requests.get(f"{PROMETHEUS_URL}/api/v1/targets", timeout=10)
            if tResp.status_code == 200:
                targets = tResp.json().get("data", {}).get("activeTargets", [])
                up_jobs = {
                    t.get("labels", {}).get("job")
                    for t in targets
                    if t.get("health") == "up"
                }
                if expected_jobs.issubset(up_jobs):
                    break
        except Exception:
            pass
        time.sleep(3)
    check(
        expected_jobs.issubset(up_jobs),
        f"Prometheus has all 8 targets UP (missing={sorted(expected_jobs - up_jobs)})",
    )

    rules_ok = False
    try:
        rResp = requests.get(f"{PROMETHEUS_URL}/api/v1/rules", timeout=10)
        if rResp.status_code == 200:
            names: set[str] = set()
            for group in rResp.json().get("data", {}).get("groups", []):
                for rule in group.get("rules", []):
                    if rule.get("name"):
                        names.add(rule["name"])
            rules_ok = {"B1SendLatencyBudgetBreach", "B5OutboxPublishLagBudgetBreach"}.issubset(names)
    except Exception:
        pass
    check(rules_ok, "Prometheus loaded B-1 and B-5 alert rules")

    print("\n== Grafana checks ==")
    try:
        health = requests.get(f"{GRAFANA_URL}/api/health", timeout=10)
        check(health.status_code == 200, "Grafana /api/health returns 200")
    except Exception as exc:
        check(False, f"Grafana health check failed: {exc}")
    try:
        auth = (GRAFANA_USER, GRAFANA_PASSWORD)
        ds = requests.get(f"{GRAFANA_URL}/api/datasources", auth=auth, timeout=10)
        ds_names = {d.get("name") for d in ds.json()} if ds.status_code == 200 else set()
        check({"Prometheus", "Loki"}.issubset(ds_names), f"Grafana provisions Prometheus and Loki datasources (found={sorted(ds_names)})")

        dash = requests.get(
            f"{GRAFANA_URL}/api/dashboards/uid/phoenixseal-overview",
            auth=auth,
            timeout=10,
        )
        panels = []
        if dash.status_code == 200:
            panels = dash.json().get("dashboard", {}).get("panels", [])
        titles = [str(p.get("title", "")).lower() for p in panels]
        has_send = any("send p95" in t for t in titles)
        has_publish = any("publish lag p95" in t or ("publish" in t and "p95" in t) for t in titles)
        has_error = any("error rate" in t for t in titles)
        has_saturation = any("saturation" in t for t in titles)
        check(dash.status_code == 200, "Grafana overview dashboard is provisioned")
        check(
            has_send and has_publish and has_error and has_saturation,
            f"Grafana dashboard has send p95, publish p95, error rate, saturation panels (titles={titles})",
        )
    except Exception as exc:
        check(False, f"Grafana provisioning checks failed: {exc}")


def verify_promtool_rules(compose_cmd: list[str]) -> None:
    """Run promtool synthetic rule tests in a container."""
    print("\n== Synthetic alert rule tests ==")
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    prom_dir = os.path.join(repo_root, "infra", "observability", "prometheus")
    runtime = "podman" if shutil.which("podman") else "docker"
    cmd = [
        runtime,
        "run",
        "--rm",
        "--entrypoint",
        "promtool",
        "-v",
        f"{prom_dir}:/etc/prometheus:ro",
        "prom/prometheus:v3.17.0",
        "test",
        "rules",
        "/etc/prometheus/alerts.test.yml",
    ]
    try:
        result = subprocess.run(cmd, capture_output=True, text=True, timeout=300)
        print(result.stdout.strip())
        if result.stderr.strip():
            print(result.stderr.strip())
        check(result.returncode == 0 and "SUCCESS" in (result.stdout + result.stderr), "promtool synthetic B-1/B-5 alert tests pass")
    except Exception as exc:
        check(False, f"promtool rule test failed to run: {exc}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify PhoenixSeal observability stack")
    parser.add_argument("--start-stack", action="store_true", help="Start compose stack first")
    parser.add_argument("--stop-stack", action="store_true", help="Stop compose stack after")
    args = parser.parse_args()

    compose_cmd = detect_compose()
    if compose_cmd is None:
        print("ERROR: no compose command found (tried podman compose, docker compose, docker-compose)")
        return 1
    print(f"Using compose command: {' '.join(compose_cmd)}")

    if args.start_stack:
        if not start_stack(compose_cmd):
            return 1

    try:
        print("\nWaiting for core and observability services...")
        if not wait_for_http(f"{KEYCLOAK_URL}/realms/{REALM}/.well-known/openid-configuration", "Keycloak", timeout=180):
            return 1
        for service, port in SERVICES:
            if not wait_for_http(f"http://127.0.0.1:{port}/actuator/health", service, timeout=240):
                return 1
        wait_for_http(f"{JAEGER_URL}/api/v3/services", "Jaeger", timeout=120)
        wait_for_http(f"{LOKI_URL}/ready", "Loki", timeout=120)
        wait_for_http(f"{PROMETHEUS_URL}/-/ready", "Prometheus", timeout=120)
        wait_for_http(f"{GRAFANA_URL}/api/health", "Grafana", timeout=120)

        verify_actuators()
        verify_trace_and_logs(compose_cmd)
        verify_prometheus_and_grafana()
        verify_promtool_rules(compose_cmd)

        print("\n" + "=" * 60)
        if failures:
            print(f"OBSERVABILITY VERIFICATION FAILED ({len(failures)} failure(s)):")
            for failure in failures:
                print(f"  - {failure}")
            return 1
        print("OBSERVABILITY VERIFICATION PASSED")
        return 0
    except Exception as exc:
        print(f"ERROR: {exc}")
        import traceback

        traceback.print_exc()
        return 1
    finally:
        if args.stop_stack:
            stop_stack(compose_cmd)


if __name__ == "__main__":
    sys.exit(main())
