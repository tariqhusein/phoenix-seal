#!/usr/bin/env python3
"""Verify the per-service OpenAPI documents.

Loads every service's ``src/main/resources/openapi.yaml`` and asserts the shared
shape (OpenAPI 3.0.3, required info fields, a paths object), the exact operation
sets for the implemented services, empty path maps for the Phase 0 shells, and the
ADR-0002 constraints that a client generator depends on.

Usage:
    uv run --with pyyaml python scripts/check-openapi.py

Exits 0 and prints ``openapi specs OK`` when every check passes; exits 1 with a
list of failures otherwise.
"""

from __future__ import annotations

import sys
from pathlib import Path
from typing import Any, Iterator

import yaml

REPO_ROOT = Path(__file__).resolve().parent.parent

METHODS = {"get", "put", "post", "delete", "options", "head", "patch", "trace"}

# service name -> (relative spec path, expected server URL, expected path -> methods)
SPECS: dict[str, dict[str, Any]] = {
    "gateway": {
        "file": "services/gateway/src/main/resources/openapi.yaml",
        "server": "http://localhost:8080",
        "paths": {
            "/api/v1/messages": {"post"},
            "/api/v1/conversations/{conversationId}/messages": {"get"},
            "/api/v1/users/{userId}/devices/{deviceId}/keys": {"put"},
            "/api/v1/users/{userId}/keys": {"get"},
        },
    },
    "key-service": {
        "file": "services/key-service/src/main/resources/openapi.yaml",
        "server": "http://localhost:8081",
        "paths": {
            "/api/v1/users/{userId}/devices/{deviceId}/keys": {"put"},
            "/api/v1/users/{userId}/keys": {"get"},
        },
    },
    "message-service": {
        "file": "services/message-service/src/main/resources/openapi.yaml",
        "server": "http://localhost:8084",
        "paths": {
            "/api/v1/messages": {"post"},
            "/api/v1/conversations/{conversationId}/messages": {"get"},
        },
    },
    "user-service": {
        "file": "services/user-service/src/main/resources/openapi.yaml",
        "server": "http://localhost:8082",
        "paths": {},
    },
    "conversation-service": {
        "file": "services/conversation-service/src/main/resources/openapi.yaml",
        "server": "http://localhost:8083",
        "paths": {},
    },
    "notification-service": {
        "file": "services/notification-service/src/main/resources/openapi.yaml",
        "server": "http://localhost:8085",
        "paths": {},
    },
    "presence-service": {
        "file": "services/presence-service/src/main/resources/openapi.yaml",
        "server": "http://localhost:8086",
        "paths": {},
    },
    "retention-worker": {
        "file": "services/retention-worker/src/main/resources/openapi.yaml",
        "server": "http://localhost:8087",
        "paths": {},
    },
}

SHELLS = {name for name, spec in SPECS.items() if not spec["paths"]}
IMPLEMENTED = set(SPECS) - SHELLS

SEND_REQUIRED_STATUSES = {
    "200",
    "201",
    "400",
    "401",
    "403",
    "404",
    "409",
    "413",
    "415",
    "500",
    "503",
}

HISTORY_PARAMS = {
    "beforeSeq": {"type": "integer", "minimum": 1},
    "afterSeq": {"type": "integer", "minimum": 0},
    "wait": {"type": "integer", "minimum": 0, "maximum": 30, "default": 0},
    "limit": {"type": "integer", "minimum": 1, "maximum": 100, "default": 50},
}

FORBIDDEN_PROPERTY_NAMES = {
    "plaintext",
    "privatekey",
    "text",
    "seed",
    "secret",
    "password",
    "token",
}

FORBIDDEN_RAW_SUBSTRINGS = (
    "testprobe",
    "plaintext",
    "privatekey",
    "private_key",
    "private key",
)

errors: list[str] = []


def fail(where: str, message: str) -> None:
    errors.append(f"{where}: {message}")


def load_spec(relative: str) -> dict[str, Any] | None:
    path = REPO_ROOT / relative
    if not path.is_file():
        fail(relative, "missing file")
        return None
    try:
        with path.open("r", encoding="utf-8") as handle:
            document = yaml.safe_load(handle)
    except yaml.YAMLError as exc:
        fail(relative, f"invalid YAML: {exc}")
        return None
    if not isinstance(document, dict):
        fail(relative, "top-level document is not a mapping")
        return None
    return document


def resolve_local_ref(document: dict[str, Any], ref: str) -> Any:
    if not ref.startswith("#/"):
        raise ValueError(f"non-local $ref {ref!r}")
    node: Any = document
    for raw_part in ref[2:].split("/"):
        part = raw_part.replace("~1", "/").replace("~0", "~")
        node = node[part]
    return node


def deref(document: dict[str, Any], node: Any) -> Any:
    seen: set[str] = set()
    while isinstance(node, dict) and "$ref" in node:
        ref = node["$ref"]
        if ref in seen:
            raise ValueError(f"circular $ref {ref!r}")
        seen.add(ref)
        node = resolve_local_ref(document, ref)
    return node


def iter_property_names(node: Any) -> Iterator[str]:
    if isinstance(node, dict):
        properties = node.get("properties")
        if isinstance(properties, dict):
            for name, child in properties.items():
                yield name
                yield from iter_property_names(child)
        for key, value in node.items():
            if key != "properties":
                yield from iter_property_names(value)
    elif isinstance(node, list):
        for item in node:
            yield from iter_property_names(item)


def iter_refs(node: Any) -> Iterator[str]:
    if isinstance(node, dict):
        ref = node.get("$ref")
        if isinstance(ref, str):
            yield ref
        for key, value in node.items():
            if key != "$ref":
                yield from iter_refs(value)
    elif isinstance(node, list):
        for item in node:
            yield from iter_refs(item)


def normalize(name: str) -> str:
    return name.replace("_", "").replace("-", "").lower()


def check_common(document: dict[str, Any], name: str, label: str) -> None:
    if document.get("openapi") != "3.0.3":
        fail(label, f"openapi must be '3.0.3', found {document.get('openapi')!r}")

    info = document.get("info")
    if not isinstance(info, dict):
        fail(label, "missing 'info' object")
    else:
        for key in ("title", "version"):
            value = info.get(key)
            if not isinstance(value, str) or not value.strip():
                fail(label, f"info.{key} must be a non-empty string")
        description = info.get("description")
        if name in SHELLS:
            if not isinstance(description, str) or "no endpoints" not in description.lower():
                fail(label, "shell info.description must say no endpoints are implemented yet")

    paths = document.get("paths")
    if not isinstance(paths, dict):
        fail(label, "missing 'paths' object")
        return

    expected_paths: dict[str, set[str]] = SPECS[name]["paths"]
    if set(paths) != set(expected_paths):
        fail(
            label,
            "path set mismatch: expected "
            f"{sorted(expected_paths)}, found {sorted(paths)}",
        )

    for path, operations in expected_paths.items():
        if path not in paths:
            continue
        path_item = paths[path]
        if not isinstance(path_item, dict):
            fail(label, f"{path}: path item is not a mapping")
            continue
        methods = {key for key in path_item if key in METHODS}
        if methods != operations:
            fail(
                label,
                f"{path}: methods expected {sorted(operations)}, found {sorted(methods)}",
            )
        if "actuator" in path:
            fail(label, f"{path}: actuator endpoints must not be documented as API operations")

    servers = document.get("servers")
    expected_server = SPECS[name]["server"]
    if not isinstance(servers, list) or not servers:
        fail(label, "missing 'servers' list")
    elif servers[0].get("url") != expected_server:
        fail(label, f"first server URL must be {expected_server}, found {servers[0].get('url')!r}")

    security = document.get("security")
    if name in IMPLEMENTED:
        schemes = document.get("components", {}).get("securitySchemes", {})
        bearer = schemes.get("bearerAuth")
        if not isinstance(bearer, dict):
            fail(label, "missing components.securitySchemes.bearerAuth")
        else:
            if bearer.get("type") != "http" or bearer.get("scheme") != "bearer":
                fail(label, "bearerAuth must be type=http, scheme=bearer")
        if not isinstance(security, list) or {"bearerAuth": []} not in security:
            fail(label, "root 'security' must require bearerAuth")

    raw_text = (REPO_ROOT / SPECS[name]["file"]).read_text(encoding="utf-8").lower()
    for needle in FORBIDDEN_RAW_SUBSTRINGS:
        if needle in raw_text:
            fail(label, f"forbidden text present: {needle!r}")
    for ref in iter_refs(document):
        if not ref.startswith("#/"):
            fail(label, f"non-local $ref present: {ref!r}")
            continue
        try:
            resolve_local_ref(document, ref)
        except (KeyError, TypeError) as exc:
            fail(label, f"unresolvable $ref {ref!r}: {exc}")
    for property_name in iter_property_names(document):
        if normalize(property_name) in FORBIDDEN_PROPERTY_NAMES:
            fail(label, f"forbidden schema property documented: {property_name!r}")

    if name in IMPLEMENTED:
        check_problem_responses(document, label)
        check_429_declared(document, label)


def check_problem_responses(document: dict[str, Any], label: str) -> None:
    components = document.get("components", {})
    responses = components.get("responses", {})
    for response_name, response in responses.items():
        try:
            resolved = deref(document, response)
        except (KeyError, ValueError, TypeError) as exc:
            fail(label, f"components.responses.{response_name}: cannot resolve ({exc})")
            continue
        content = resolved.get("content")
        if not isinstance(content, dict) or "application/problem+json" not in content:
            fail(
                label,
                f"components.responses.{response_name}: missing application/problem+json",
            )
            continue
        schema_ref = content["application/problem+json"].get("schema", {}).get("$ref", "")
        if not schema_ref.endswith("/Problem"):
            fail(
                label,
                f"components.responses.{response_name}: schema is not the Problem schema",
            )

    paths = document.get("paths", {})
    for path, path_item in paths.items():
        for method, operation in path_item.items():
            if method not in METHODS or not isinstance(operation, dict):
                continue
            for status, response in operation.get("responses", {}).items():
                try:
                    resolved = deref(document, response)
                except (KeyError, ValueError, TypeError) as exc:
                    fail(label, f"{method.upper()} {path} {status}: cannot resolve ({exc})")
                    continue
                if status.startswith(("4", "5")):
                    content = resolved.get("content")
                    if not isinstance(content, dict) or (
                        "application/problem+json" not in content
                    ):
                        fail(
                            label,
                            f"{method.upper()} {path} {status}: error is not problem+json",
                        )


def check_429_declared(document: dict[str, Any], label: str) -> None:
    for path, path_item in document.get("paths", {}).items():
        for method, operation in path_item.items():
            if method not in METHODS or not isinstance(operation, dict):
                continue
            response = operation.get("responses", {}).get("429")
            if response is None:
                fail(label, f"{method.upper()} {path}: missing declared 429 rate-limited")
                continue
            try:
                resolved = deref(document, response)
            except (KeyError, ValueError, TypeError):
                continue
            description = str(resolved.get("description", "")).lower()
            if "not emitted" not in description:
                fail(
                    label,
                    f"{method.upper()} {path}: 429 must be marked declared but not emitted",
                )


def check_message_send(document: dict[str, Any], label: str) -> None:
    operation = document.get("paths", {}).get("/api/v1/messages", {}).get("post")
    if not isinstance(operation, dict):
        fail(label, "missing POST /api/v1/messages")
        return
    responses = operation.get("responses", {})
    missing = SEND_REQUIRED_STATUSES - set(responses)
    if missing:
        fail(label, f"POST /api/v1/messages missing statuses {sorted(missing)}")

    for status in ("200", "201"):
        response = deref(document, responses.get(status, {}))
        content = response.get("content", {}).get("application/json", {})
        ref = content.get("schema", {}).get("$ref", "")
        if not ref.endswith("/SendMessageResponse"):
            fail(label, f"POST /api/v1/messages {status} must return SendMessageResponse")

    conflict = deref(document, responses.get("409", {}))
    content = conflict.get("content", {}).get("application/problem+json", {})
    ref = content.get("schema", {}).get("$ref", "")
    if not ref.endswith("/Problem"):
        fail(label, "POST /api/v1/messages 409 must return Problem")


def check_message_history(document: dict[str, Any], label: str) -> None:
    operation = (
        document.get("paths", {})
        .get("/api/v1/conversations/{conversationId}/messages", {})
        .get("get")
    )
    if not isinstance(operation, dict):
        fail(label, "missing GET /api/v1/conversations/{conversationId}/messages")
        return

    params = {
        param.get("name"): param
        for param in map(lambda p: deref(document, p), operation.get("parameters", []))
        if param.get("in") == "query"
    }
    for name, expected in HISTORY_PARAMS.items():
        param = params.get(name)
        if param is None:
            fail(label, f"history query parameter {name!r} is missing")
            continue
        schema = param.get("schema", {})
        for key, value in expected.items():
            if schema.get(key) != value:
                fail(
                    label,
                    f"history parameter {name!r} {key} must be {value!r}, "
                    f"found {schema.get(key)!r}",
                )


def main() -> int:
    for name in sorted(SPECS):
        label = f"{name} ({SPECS[name]['file']})"
        document = load_spec(SPECS[name]["file"])
        if document is None:
            continue
        check_common(document, name, label)
        if name in {"message-service", "gateway"}:
            check_message_send(document, label)
            check_message_history(document, label)
        if name == "gateway":
            gateway_paths = set(document.get("paths", {}))
            expected = set(SPECS["gateway"]["paths"])
            if gateway_paths != expected:
                fail(label, f"gateway must expose exactly the four routed paths {sorted(expected)}")

    if errors:
        print(f"openapi specs FAILED ({len(errors)} problem(s))", file=sys.stderr)
        for error in errors:
            print(f"  - {error}", file=sys.stderr)
        return 1

    print("openapi specs OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
