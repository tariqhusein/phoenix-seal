#!/usr/bin/env python3
"""Static verification of the PhoenixSeal Kubernetes Helm chart.

Runs ``helm lint`` and ``helm template`` against ``infra/k8s`` and checks the
rendered manifests and the repository source tree against the Kubernetes
deployment acceptance matrix:

- 9 Deployments, 9 Services, 9 ConfigMaps, 1 gateway-only Ingress (28 docs)
- release namespace propagation via an alternate-namespace render
- images, pull secret, resources, probes, non-root/read-only security context
- every env entry uses ConfigMap/Secret key refs; no Secret resource or value
- ClusterIP service ports and selectors match each Deployment
- gateway Ingress path, rewrite, TLS and backend; no downstream Ingress
- client-facing Keycloak/MinIO placeholders vs in-cluster internal endpoints
- all nine Dockerfiles: configured port, OTel agent, UID/GID 10001, non-root
- notification-service probe/Prometheus/JSON logging baseline

Usage:
    python scripts/verify-k8s-manifests.py [--helm <path-to-helm>]
"""

from __future__ import annotations

import argparse
import re
import shutil
import subprocess
import sys
from collections import Counter
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

import yaml

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")

ROOT = Path(__file__).resolve().parent.parent
CHART = ROOT / "infra" / "k8s"
README = CHART / "README.md"

SERVICES: dict[str, int] = {
    "gateway": 8080,
    "key-service": 8081,
    "user-service": 8082,
    "presence-service": 8083,
    "message-service": 8084,
    "conversation-service": 8085,
    "retention-worker": 8087,
    "media-service": 8090,
    "notification-service": 8085,
}

# env var name -> Secret key name for each service's <service>-secret.
SECRET_ENV: dict[str, dict[str, str]] = {
    "gateway": {},
    "key-service": {"POSTGRES_PASSWORD": "POSTGRES_PASSWORD"},
    "user-service": {"PHOENIXSEAL_DB_PASSWORD": "PHOENIXSEAL_DB_PASSWORD"},
    "presence-service": {"PHOENIXSEAL_DB_PASSWORD": "PHOENIXSEAL_DB_PASSWORD"},
    "conversation-service": {"SPRING_DATASOURCE_PASSWORD": "SPRING_DATASOURCE_PASSWORD"},
    "message-service": {"POSTGRES_PASSWORD": "POSTGRES_PASSWORD"},
    "media-service": {
        "POSTGRES_PASSWORD": "POSTGRES_PASSWORD",
        "PHOENIXSEAL_MINIO_ACCESS_KEY": "PHOENIXSEAL_MINIO_ACCESS_KEY",
        "PHOENIXSEAL_MINIO_SECRET_KEY": "PHOENIXSEAL_MINIO_SECRET_KEY",
    },
    "retention-worker": {},
    "notification-service": {},
}

DB_URL_ENV: dict[str, str] = {
    "key-service": "SPRING_DATASOURCE_URL",
    "user-service": "PHOENIXSEAL_USER_DB_URL",
    "presence-service": "PHOENIXSEAL_PRESENCE_DB_URL",
    "conversation-service": "SPRING_DATASOURCE_URL",
    "message-service": "SPRING_DATASOURCE_URL",
    "media-service": "SPRING_DATASOURCE_URL",
}

SENSITIVE_KEY_RE = re.compile(
    r"(?i)(password|passwd|secret|token|credential|private[_-]?key|access[_-]?key)"
)
SENSITIVE_VALUE_TOKENS = (
    "minioadmin",
    "change-in-production",
    "gateway-secret",
    "phoenixseal-password",
)


class Verifier:
    def __init__(self) -> None:
        self.failures: list[str] = []
        self.passed = 0

    def check(self, condition: bool, message: str) -> bool:
        if condition:
            self.passed += 1
            print(f"  [PASS] {message}")
        else:
            self.failures.append(message)
            print(f"  [FAIL] {message}")
        return bool(condition)

    def section(self, title: str) -> None:
        print(f"\n== {title}")


def parse_cpu_millicores(value: Any) -> int:
    text = str(value)
    if text.endswith("m"):
        return int(text[:-1])
    return int(float(text) * 1000)


def parse_memory_mi(value: Any) -> float:
    text = str(value)
    if text.endswith("Mi"):
        return float(text[:-2])
    if text.endswith("Gi"):
        return float(text[:-2]) * 1024
    if text.endswith("Ki"):
        return float(text[:-2]) / 1024
    return float(text)


def run_helm(helm: str, args: list[str], v: Verifier) -> str | None:
    cmd = [helm, *args]
    result = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True, encoding="utf-8")
    if result.returncode != 0:
        v.check(False, f"command failed ({result.returncode}): {' '.join(cmd)}")
        if result.stderr.strip():
            print(result.stderr.strip())
        if result.stdout.strip():
            print(result.stdout.strip())
        return None
    return result.stdout


def render_docs(helm: str, namespace: str, v: Verifier) -> list[dict[str, Any]] | None:
    out = run_helm(
        helm,
        ["template", "phoenix-seal", str(CHART), "--namespace", namespace],
        v,
    )
    if out is None:
        return None
    try:
        docs = [doc for doc in yaml.safe_load_all(out) if doc]
    except yaml.YAMLError as exc:
        v.check(False, f"rendered YAML for namespace {namespace} parses: {exc}")
        return None
    return docs


def check_chart_source(v: Verifier) -> None:
    chart_file = CHART / "Chart.yaml"
    v.check(chart_file.is_file(), "Chart.yaml exists at the chart root")
    if chart_file.is_file():
        chart = yaml.safe_load(chart_file.read_text(encoding="utf-8"))
        v.check(chart.get("apiVersion") == "v2", "Chart.yaml uses Helm apiVersion v2")
        v.check(chart.get("name") == "phoenix-seal", "Chart.yaml name is phoenix-seal")
        v.check(str(chart.get("version")) == "0.1.0", "Chart.yaml version is 0.1.0")
        v.check(bool(chart.get("appVersion")), "Chart.yaml declares appVersion")

    v.check((CHART / "values.yaml").is_file(), "values.yaml exists")
    v.check((CHART / "templates" / "_helpers.tpl").is_file(), "templates/_helpers.tpl exists")

    for svc in SERVICES:
        svc_dir = CHART / "templates" / svc
        for kind in ("deployment", "service", "configmap"):
            v.check((svc_dir / f"{kind}.yaml").is_file(), f"template {svc}/{kind}.yaml exists")
        ingress = svc_dir / "ingress.yaml"
        if svc == "gateway":
            v.check(ingress.is_file(), "gateway/ingress.yaml exists")
        else:
            v.check(not ingress.exists(), f"{svc} has no Ingress template")

    template_files = list((CHART / "templates").rglob("*"))
    secret_templates = [
        p
        for p in template_files
        if p.is_file() and ("secret" in p.name.lower() or re.search(r"kind:\s*Secret\b", p.read_text(encoding="utf-8")))
    ]
    v.check(not secret_templates, "no Secret template exists under infra/k8s/templates")

    kustomizations = [
        p
        for p in ROOT.rglob("kustomization.y*ml")
        if ".git" not in p.parts and "target" not in p.parts and "node_modules" not in p.parts
    ]
    v.check(not kustomizations, "no kustomization.yaml exists in the repository")

    values = yaml.safe_load((CHART / "values.yaml").read_text(encoding="utf-8"))
    v.check("namespace" not in values, "values.yaml has no namespace key")
    v.check(values.get("image", {}).get("registry") == "ghcr.io/tariqhusein", "image registry default is ghcr.io/tariqhusein")
    v.check(values.get("image", {}).get("tag") == "latest", "image tag default is latest")
    v.check("ghcr-pull-secret" in values.get("imagePullSecrets", []), "imagePullSecrets includes ghcr-pull-secret")
    ingress_values = values.get("ingress", {})
    v.check(ingress_values.get("host") == "phoenixseal.example.com", "ingress host default is phoenixseal.example.com")
    v.check(ingress_values.get("className") == "nginx", "ingress className default is nginx")
    v.check(
        ingress_values.get("certManagerClusterIssuer") == "letsencrypt-prod",
        "cert-manager ClusterIssuer default is letsencrypt-prod",
    )
    v.check(ingress_values.get("tlsSecretName") == "phoenixseal-tls", "TLS secret default is phoenixseal-tls")

    # Scan values for credential keys/values outside the explicit ref-only secretEnv maps.
    allowed_reference_keys = {"tlsSecretName", "imagePullSecrets"}

    def scan_values(node: Any, path: str, in_secret_env: bool = False) -> None:
        if isinstance(node, dict):
            for key, child in node.items():
                key_text = str(key)
                child_path = f"{path}.{key_text}"
                if not in_secret_env and key_text == "secretEnv":
                    scan_values(child, child_path, in_secret_env=True)
                    continue
                if (
                    not in_secret_env
                    and key_text not in allowed_reference_keys
                    and SENSITIVE_KEY_RE.search(key_text)
                ):
                    v.check(False, f"values.yaml has sensitive key at {child_path}")
                if in_secret_env:
                    v.check(isinstance(child, str), f"values.yaml {child_path} is a Secret key reference")
                else:
                    scan_values(child, child_path)
        elif isinstance(node, list):
            for index, child in enumerate(node):
                scan_values(child, f"{path}[{index}]")
        elif isinstance(node, str):
            for token in SENSITIVE_VALUE_TOKENS:
                if token in node.lower():
                    v.check(False, f"values.yaml has secret-like value at {path}: {node}")

    scan_values(values, "values")
    v.check(True, "values.yaml contains only non-sensitive values")

    for svc, expected in SECRET_ENV.items():
        svc_values = values.get("services", {}).get(svc, {})
        v.check(svc_values.get("port") == SERVICES[svc], f"values.yaml {svc} port is {SERVICES[svc]}")
        secret_env = svc_values.get("secretEnv", {})
        v.check(secret_env == expected, f"values.yaml {svc} secretEnv maps expected Secret keys only")
        for env_key in svc_values.get("env", {}):
            v.check(
                not SENSITIVE_KEY_RE.search(str(env_key)),
                f"values.yaml {svc} env has no sensitive key {env_key}",
            )


def expected_doc_name(kind: str, svc: str) -> str:
    if kind == "ConfigMap":
        return f"{svc}-config"
    return svc


def check_rendered(
    docs: list[dict[str, Any]],
    namespace: str,
    v: Verifier,
    label_prefix: str = "",
) -> None:
    prefix = f"{label_prefix} " if label_prefix else ""
    kinds = Counter(doc.get("kind") for doc in docs)
    v.check(len(docs) == 28, f"{prefix}render emits 28 resources (got {len(docs)})")
    v.check(kinds.get("Deployment", 0) == 9, f"{prefix}9 Deployments rendered")
    v.check(kinds.get("Service", 0) == 9, f"{prefix}9 Services rendered")
    v.check(kinds.get("ConfigMap", 0) == 9, f"{prefix}9 ConfigMaps rendered")
    v.check(kinds.get("Ingress", 0) == 1, f"{prefix}exactly 1 Ingress rendered")
    v.check(kinds.get("Secret", 0) == 0, f"{prefix}no Secret kind rendered")
    v.check(kinds.get("Namespace", 0) == 0, f"{prefix}no Namespace resource rendered")

    for doc in docs:
        actual_ns = doc.get("metadata", {}).get("namespace")
        v.check(
            actual_ns == namespace,
            f"{prefix}{doc.get('kind')}/{doc.get('metadata', {}).get('name')} namespace is {namespace}",
        )

    by_kind_name: dict[tuple[str, str], dict[str, Any]] = {
        (doc.get("kind"), doc.get("metadata", {}).get("name")): doc for doc in docs
    }

    deployments: dict[str, dict[str, Any]] = {}
    for svc, port in SERVICES.items():
        prefix_name = f"{prefix}{svc}:"
        dep = by_kind_name.get(("Deployment", svc))
        svc_doc = by_kind_name.get(("Service", svc))
        cm = by_kind_name.get(("ConfigMap", f"{svc}-config"))
        if not v.check(dep is not None, f"{prefix_name} Deployment exists"):
            continue
        deployments[svc] = dep
        v.check(svc_doc is not None, f"{prefix_name} Service exists")
        v.check(cm is not None, f"{prefix_name} ConfigMap {svc}-config exists")

        dep_labels = dep.get("metadata", {}).get("labels", {})
        v.check(dep_labels.get("app.kubernetes.io/name") == svc, f"{prefix_name} Deployment label name is {svc}")
        v.check(dep_labels.get("app.kubernetes.io/part-of") == "phoenix-seal", f"{prefix_name} Deployment part-of phoenix-seal")

        spec = dep.get("spec", {})
        selector_labels = spec.get("selector", {}).get("matchLabels", {})
        pod_spec = spec.get("template", {}).get("spec", {})
        pod_labels = spec.get("template", {}).get("metadata", {}).get("labels", {})
        v.check(
            selector_labels and all(pod_labels.get(k) == val for k, val in selector_labels.items()),
            f"{prefix_name} Deployment selector matches pod template labels",
        )

        pull_secrets = [item.get("name") for item in pod_spec.get("imagePullSecrets", [])]
        v.check("ghcr-pull-secret" in pull_secrets, f"{prefix_name} imagePullSecrets includes ghcr-pull-secret")

        pod_sc = pod_spec.get("securityContext", {})
        v.check(pod_sc.get("runAsNonRoot") is True, f"{prefix_name} pod runAsNonRoot")
        v.check(pod_sc.get("runAsUser") == 10001, f"{prefix_name} pod runAsUser 10001")
        v.check(pod_sc.get("runAsGroup") == 10001, f"{prefix_name} pod runAsGroup 10001")
        v.check(
            pod_sc.get("seccompProfile", {}).get("type") == "RuntimeDefault",
            f"{prefix_name} pod seccompProfile RuntimeDefault",
        )

        containers = pod_spec.get("containers", [])
        if not v.check(len(containers) == 1, f"{prefix_name} Deployment has one container"):
            continue
        container = containers[0]
        v.check(container.get("name") == svc, f"{prefix_name} container name is {svc}")
        v.check(
            container.get("image") == f"ghcr.io/tariqhusein/phoenix-seal-{svc}:latest",
            f"{prefix_name} image is ghcr.io/tariqhusein/phoenix-seal-{svc}:latest",
        )

        ports = container.get("ports", [])
        v.check(
            len(ports) == 1 and ports[0].get("containerPort") == port,
            f"{prefix_name} containerPort is {port}",
        )
        port_name = ports[0].get("name", "http") if ports else "http"

        resources = container.get("resources", {})
        limits = resources.get("limits", {})
        requests = resources.get("requests", {})
        v.check(str(limits.get("cpu")) == "500m", f"{prefix_name} CPU limit is 500m")
        v.check(str(limits.get("memory")) == "512Mi", f"{prefix_name} memory limit is 512Mi")
        v.check(
            "cpu" in requests and parse_cpu_millicores(requests["cpu"]) < parse_cpu_millicores(limits.get("cpu")),
            f"{prefix_name} CPU request is present and below the limit",
        )
        v.check(
            "memory" in requests and parse_memory_mi(requests["memory"]) < parse_memory_mi(limits.get("memory")),
            f"{prefix_name} memory request is present and below the limit",
        )

        readiness = container.get("readinessProbe", {}).get("httpGet", {})
        liveness = container.get("livenessProbe", {}).get("httpGet", {})
        v.check(
            readiness.get("path") == "/actuator/health/readiness"
            and readiness.get("port") == port_name,
            f"{prefix_name} readiness probe targets /actuator/health/readiness",
        )
        v.check(
            liveness.get("path") == "/actuator/health/liveness"
            and liveness.get("port") == port_name,
            f"{prefix_name} liveness probe targets /actuator/health/liveness",
        )

        sc = container.get("securityContext", {})
        v.check(sc.get("readOnlyRootFilesystem") is True, f"{prefix_name} readOnlyRootFilesystem")
        v.check(sc.get("runAsNonRoot") is True, f"{prefix_name} container runAsNonRoot")
        v.check(sc.get("runAsUser") == 10001, f"{prefix_name} container runAsUser 10001")
        v.check(sc.get("runAsGroup") == 10001, f"{prefix_name} container runAsGroup 10001")
        v.check(sc.get("allowPrivilegeEscalation") is False, f"{prefix_name} allowPrivilegeEscalation false")
        v.check(
            "ALL" in sc.get("capabilities", {}).get("drop", []),
            f"{prefix_name} capabilities drop ALL",
        )
        mounts = container.get("volumeMounts", [])
        volumes = pod_spec.get("volumes", [])
        v.check(
            any(m.get("mountPath") == "/tmp" for m in mounts)
            and any(vol.get("name") == "tmp" and "emptyDir" in vol for vol in volumes),
            f"{prefix_name} /tmp is an emptyDir volume",
        )

        cm_data = (cm or {}).get("data", {})
        env_entries = container.get("env", [])
        v.check(len(env_entries) > 0, f"{prefix_name} has env entries")
        seen_secret_refs: dict[str, str] = {}
        referenced_cm_keys: set[str] = set()
        env_ok = True
        for entry in env_entries:
            name = entry.get("name", "<unnamed>")
            if "value" in entry or not isinstance(entry.get("valueFrom"), dict):
                v.check(False, f"{prefix_name} env {name} has no literal value and uses valueFrom")
                env_ok = False
                continue
            value_from = entry["valueFrom"]
            if set(value_from.keys()) - {"configMapKeyRef", "secretKeyRef"} or len(value_from) != 1:
                v.check(False, f"{prefix_name} env {name} uses a ConfigMap/Secret key ref only")
                env_ok = False
                continue
            if "configMapKeyRef" in value_from:
                ref = value_from["configMapKeyRef"]
                if ref.get("name") != f"{svc}-config":
                    v.check(False, f"{prefix_name} env {name} references ConfigMap {svc}-config")
                    env_ok = False
                key = ref.get("key")
                if key not in cm_data:
                    v.check(False, f"{prefix_name} env {name} key {key} exists in {svc}-config")
                    env_ok = False
                else:
                    referenced_cm_keys.add(key)
            else:
                ref = value_from["secretKeyRef"]
                if ref.get("name") != f"{svc}-secret":
                    v.check(False, f"{prefix_name} env {name} references Secret {svc}-secret")
                    env_ok = False
                key = ref.get("key")
                expected_key = SECRET_ENV[svc].get(name)
                if expected_key is None or key != expected_key:
                    v.check(False, f"{prefix_name} env {name} has expected Secret key for {svc}-secret")
                    env_ok = False
                seen_secret_refs[name] = key or ""
        v.check(env_ok, f"{prefix_name} every env entry uses a ConfigMap/Secret key ref")
        v.check(
            seen_secret_refs == SECRET_ENV[svc],
            f"{prefix_name} Secret refs are exactly the expected {svc}-secret keys",
        )
        if cm is not None:
            v.check(
                referenced_cm_keys == set(cm_data.keys()),
                f"{prefix_name} ConfigMap keys are all consumed via env refs",
            )
            for key, value in cm_data.items():
                v.check(
                    not SENSITIVE_KEY_RE.search(str(key)),
                    f"{prefix_name} ConfigMap has no sensitive key {key}",
                )
                for token in SENSITIVE_VALUE_TOKENS:
                    if token in str(value).lower():
                        v.check(False, f"{prefix_name} ConfigMap {key} contains secret-like value")
            v.check(True, f"{prefix_name} ConfigMap values are non-sensitive")

        if svc_doc is not None:
            svc_spec = svc_doc.get("spec", {})
            v.check(svc_spec.get("type") == "ClusterIP", f"{prefix_name} Service type is ClusterIP")
            svc_ports = svc_spec.get("ports", [])
            v.check(
                len(svc_ports) == 1 and svc_ports[0].get("port") == port,
                f"{prefix_name} Service port is {port}",
            )
            svc_selector = svc_spec.get("selector", {})
            v.check(
                svc_selector
                and all(pod_labels.get(k) == val for k, val in svc_selector.items()),
                f"{prefix_name} Service selector matches Deployment pod labels",
            )

    # DB-per-service URLs must remain distinct.
    db_urls: list[tuple[str, str]] = []
    for svc, env_key in DB_URL_ENV.items():
        cm = by_kind_name.get(("ConfigMap", f"{svc}-config"))
        if cm:
            db_urls.append((svc, cm.get("data", {}).get(env_key, "")))
    v.check(all(url for _, url in db_urls), f"{prefix}every database-backed service has its own DB URL")
    url_values = [url for _, url in db_urls]
    v.check(len(set(url_values)) == len(url_values), f"{prefix}database URLs are distinct per service (ADR-0001)")

    # External URL defaults and internal endpoints.
    gateway_cm = by_kind_name.get(("ConfigMap", "gateway-config"))
    media_cm = by_kind_name.get(("ConfigMap", "media-service-config"))
    if gateway_cm:
        gw_data = gateway_cm.get("data", {})
        issuer = gw_data.get("PHOENIXSEAL_KEYCLOAK_ISSUER_URI", "")
        jwks = gw_data.get("PHOENIXSEAL_KEYCLOAK_JWKS_URI", "")
        v.check(
            issuer == "https://keycloak.phoenixseal.example.com/realms/phoenixseal",
            f"{prefix}gateway Keycloak issuer default is the public placeholder",
        )
        v.check(
            jwks == "http://keycloak:8080/realms/phoenixseal/protocol/openid-connect/certs",
            f"{prefix}gateway Keycloak JWKS URI remains in-cluster",
        )
        issuer_host = urlparse(issuer).hostname or ""
        v.check(
            urlparse(issuer).scheme == "https"
            and "." in issuer_host
            and not issuer_host.endswith(".svc.cluster.local")
            and issuer_host not in {"keycloak", "localhost"},
            f"{prefix}gateway Keycloak issuer is externally routable",
        )
        jwks_host = urlparse(jwks).hostname or ""
        v.check(
            jwks_host in {"keycloak"} or jwks_host.endswith(".svc.cluster.local"),
            f"{prefix}gateway Keycloak JWKS host is in-cluster",
        )
    if media_cm:
        media_data = media_cm.get("data", {})
        public_endpoint = media_data.get("PHOENIXSEAL_MINIO_PUBLIC_ENDPOINT", "")
        internal_endpoint = media_data.get("PHOENIXSEAL_MINIO_ENDPOINT", "")
        v.check(
            public_endpoint == "https://minio.phoenixseal.example.com",
            f"{prefix}media MinIO public endpoint default is the public placeholder",
        )
        v.check(
            internal_endpoint == "http://minio:9000",
            f"{prefix}media internal MinIO endpoint remains in-cluster",
        )
        public_host = urlparse(public_endpoint).hostname or ""
        v.check(
            urlparse(public_endpoint).scheme == "https"
            and "." in public_host
            and not public_host.endswith(".svc.cluster.local")
            and public_host not in {"minio", "localhost"},
            f"{prefix}media MinIO public endpoint is externally routable",
        )
        internal_host = urlparse(internal_endpoint).hostname or ""
        v.check(
            internal_host in {"minio"} or internal_host.endswith(".svc.cluster.local"),
            f"{prefix}media internal MinIO host is in-cluster",
        )

    # Only gateway Ingress, with expected path, rewrite, TLS and backend.
    ingress_docs = [doc for doc in docs if doc.get("kind") == "Ingress"]
    if v.check(len(ingress_docs) == 1, f"{prefix}exactly one Ingress resource"):
        ingress = ingress_docs[0]
        v.check(ingress.get("metadata", {}).get("name") == "gateway", f"{prefix}Ingress is named gateway")
        annotations = ingress.get("metadata", {}).get("annotations", {})
        v.check(
            annotations.get("nginx.ingress.kubernetes.io/use-regex") == "true",
            f"{prefix}Ingress enables NGINX regex",
        )
        v.check(
            annotations.get("nginx.ingress.kubernetes.io/rewrite-target") == "/$1",
            f"{prefix}Ingress rewrites to /$1",
        )
        v.check(
            annotations.get("cert-manager.io/cluster-issuer") == "letsencrypt-prod",
            f"{prefix}Ingress uses cert-manager ClusterIssuer letsencrypt-prod",
        )
        spec = ingress.get("spec", {})
        v.check(spec.get("ingressClassName") == "nginx", f"{prefix}Ingress class is nginx")
        tls = spec.get("tls", [])
        v.check(
            len(tls) == 1
            and tls[0].get("secretName") == "phoenixseal-tls"
            and "phoenixseal.example.com" in tls[0].get("hosts", []),
            f"{prefix}Ingress TLS configures host and secret phoenixseal-tls",
        )
        rules = spec.get("rules", [])
        rule_hosts = [rule.get("host") for rule in rules]
        v.check(rule_hosts == ["phoenixseal.example.com"], f"{prefix}Ingress rule host is phoenixseal.example.com")
        paths = rules[0].get("http", {}).get("paths", []) if rules else []
        if v.check(len(paths) == 1, f"{prefix}Ingress has one path"):
            path = paths[0]
            backend = path.get("backend", {}).get("service", {})
            v.check(path.get("path") == "/api/gateway/(.*)", f"{prefix}Ingress path is /api/gateway/(.*)")
            v.check(path.get("pathType") == "ImplementationSpecific", f"{prefix}Ingress pathType is ImplementationSpecific")
            v.check(backend.get("name") == "gateway", f"{prefix}Ingress backend service is gateway")
            v.check(backend.get("port", {}).get("number") == 8080, f"{prefix}Ingress backend port is 8080")

    # No Ingress for downstream services.
    ingress_names = [doc.get("metadata", {}).get("name") for doc in ingress_docs]
    v.check(ingress_names == ["gateway"], f"{prefix}no downstream service has an Ingress")


def check_dockerfiles(v: Verifier) -> None:
    v.section("Dockerfiles (all nine services)")
    for svc, port in SERVICES.items():
        path = ROOT / "services" / svc / "Dockerfile"
        v.check(path.is_file(), f"{svc} Dockerfile exists")
        if not path.is_file():
            continue
        text = path.read_text(encoding="utf-8")
        lines = text.splitlines()
        v.check(
            any(re.match(rf"\s*EXPOSE\s+{port}\s*$", line) for line in lines),
            f"{svc} Dockerfile EXPOSE {port}",
        )
        v.check("opentelemetry-javaagent.jar" in text, f"{svc} Dockerfile installs the OTel Java agent")
        v.check("2.34.0" in text, f"{svc} Dockerfile pins OTel agent v2.34.0")
        v.check("sha256sum -c" in text, f"{svc} Dockerfile verifies OTel agent checksum")
        v.check(
            bool(re.search(r"addgroup\s+.*\b10001\b", text))
            and bool(re.search(r"adduser\s+.*\b10001\b", text)),
            f"{svc} Dockerfile creates group and user UID/GID 10001",
        )
        v.check(
            any(re.match(r"\s*USER\s+10001:10001\s*$", line) for line in lines),
            f"{svc} Dockerfile runs as USER 10001:10001",
        )
        v.check("USER root" not in text, f"{svc} Dockerfile does not run as root")
        v.check(
            'ENTRYPOINT ["java", "-javaagent:/otel/opentelemetry-javaagent.jar", "-jar", "app.jar"]' in text,
            f"{svc} Dockerfile preserves the Java entrypoint with OTel agent",
        )
        if svc == "notification-service":
            v.check("gcompat" not in text, "notification-service Dockerfile needs no gcompat shim")


def check_notification_baseline(v: Verifier) -> None:
    v.section("notification-service probe, metrics and JSON logging baseline")
    resources = ROOT / "services" / "notification-service" / "src" / "main" / "resources"
    app_yml = resources / "application.yml"
    logback = resources / "logback-spring.xml"
    pom = ROOT / "services" / "notification-service" / "pom.xml"
    v.check(app_yml.is_file(), "notification-service application.yml exists")
    if app_yml.is_file():
        config = yaml.safe_load(app_yml.read_text(encoding="utf-8"))
        v.check(config.get("server", {}).get("port") == 8085, "notification-service keeps server.port 8085")
        management = config.get("management", {})
        exposure = management.get("endpoints", {}).get("web", {}).get("exposure", {}).get("include", "")
        include_parts = [part.strip() for part in str(exposure).split(",")]
        v.check(
            set(include_parts) >= {"health", "info", "metrics", "prometheus"},
            "notification-service exposes health,info,metrics,prometheus",
        )
        health = management.get("endpoint", {}).get("health", {})
        v.check(health.get("probes", {}).get("enabled") is True, "notification-service enables health probes")
        v.check(health.get("show-details") == "never", "notification-service hides health details")
        groups = health.get("group", {})
        v.check(
            groups.get("liveness", {}).get("include") == "livenessState",
            "notification-service liveness group is livenessState only",
        )
        v.check(
            groups.get("readiness", {}).get("include") == "readinessState",
            "notification-service readiness group is readinessState only",
        )
        histogram = (
            management.get("metrics", {})
            .get("distribution", {})
            .get("percentiles-histogram", {})
            .get("http.server.requests")
        )
        v.check(histogram is True, "notification-service enables http.server.requests histograms")
    v.check(logback.is_file(), "notification-service logback-spring.xml exists")
    if logback.is_file():
        logback_text = logback.read_text(encoding="utf-8")
        v.check("LoggingEventCompositeJsonEncoder" in logback_text, "notification-service JSON console encoder configured")
        v.check("Loki4jAppender" in logback_text, "notification-service Loki appender configured")
        v.check('name="docker"' in logback_text and "LOKI_URL" in logback_text, "notification-service Loki appender gated by docker profile")
    v.check(pom.is_file(), "notification-service pom.xml exists")
    if pom.is_file():
        v.check(
            "micrometer-registry-prometheus" in pom.read_text(encoding="utf-8"),
            "notification-service pom includes micrometer-registry-prometheus",
        )


def check_readme(v: Verifier) -> None:
    v.section("Operator README")
    v.check(README.is_file(), "infra/k8s/README.md exists")
    if not README.is_file():
        return
    text = README.read_text(encoding="utf-8")
    required = [
        "helm upgrade --install",
        "--namespace phoenixseal",
        "--create-namespace",
        "ghcr-pull-secret",
        "ghcr.io/tariqhusein/phoenix-seal-<service>:<tag>",
        "PHOENIXSEAL_KEYCLOAK_ISSUER_URI",
        "https://keycloak.phoenixseal.example.com/realms/phoenixseal",
        "PHOENIXSEAL_MINIO_PUBLIC_ENDPOINT",
        "https://minio.phoenixseal.example.com",
        "override",
        "verify-k8s-manifests.py",
        "ClusterIP",
        "Ingress",
    ]
    for token in required:
        v.check(token in text, f"README documents {token}")
    for svc, secret_map in SECRET_ENV.items():
        if not secret_map:
            continue
        secret_name = f"{svc}-secret"
        v.check(secret_name in text, f"README documents secret {secret_name}")
        for key in secret_map.values():
            v.check(key in text, f"README documents secret key {key} for {svc}")
    v.check("keycloak:8080" in text, "README notes gateway JWKS stays in-cluster")
    v.check("minio:9000" in text, "README notes media internal MinIO endpoint stays in-cluster")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--helm", default=None, help="path to the helm executable (defaults to PATH)")
    args = parser.parse_args()

    helm = args.helm or shutil.which("helm")
    v = Verifier()
    if not helm or not Path(helm).is_file():
        print("ERROR: helm executable not found; install Helm or pass --helm <path>")
        return 2

    v.section("Chart source tree and values hygiene")
    check_chart_source(v)

    v.section("helm lint")
    helm_lint = run_helm(helm, ["lint", str(CHART)], v)
    v.check(helm_lint is not None, "helm lint infra/k8s exits 0")

    v.section("Render --namespace phoenixseal")
    docs = render_docs(helm, "phoenixseal", v)
    if docs is not None:
        check_rendered(docs, "phoenixseal", v)

    v.section("Render --namespace alternate (namespace propagation)")
    alternate_docs = render_docs(helm, "alternate", v)
    if alternate_docs is not None:
        check_rendered(alternate_docs, "alternate", v, label_prefix="alternate:")

    check_dockerfiles(v)
    check_notification_baseline(v)
    check_readme(v)

    print(f"\n{v.passed} checks passed, {len(v.failures)} failed")
    if v.failures:
        print("\nFailures:")
        for failure in v.failures:
            print(f"  - {failure}")
        return 1
    print("All Kubernetes manifest checks passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
