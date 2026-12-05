---
title: 'OpenAPI specs for every service in resources'
type: feature
ticket: ''
created: '2026-12-05'
status: built
baseline_revision: ee3f8587d5a81cbabfd514f5a7c7717ce7db2e12
route: full
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: ["quick"]
review_loop_iteration: 0
context:
  - '{project-root}/docs/adr/0002-api-event-and-envelope-conventions.md'
  - '{project-root}/_bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The HTTP contract exists only as ADR-0002 prose, `contract.yaml`, and Spring annotations. There is no per-service OpenAPI document a client generator, Swagger UI, or reviewer can load, so every consumer must reverse-engineer the controllers.

**Approach:** Add one static `openapi.yaml` to every service's `src/main/resources`, mirroring ADR-0002 / `contract.yaml` for implemented endpoints and declaring an empty, valid surface for the five Phase 0 shells.

## Boundaries & Constraints

**Always:** Documentation only — no runtime dependency, no springdoc, no controller or pom changes. Wire shapes, status codes, and problem codes mirror ADR-0002 and `contract.yaml`; the ADR wins on disagreement. Every spec is self-contained (no cross-module `$ref`). Authenticated operations use a bearer-JWT `securityScheme`; every failure is `application/problem+json` with the `Problem` schema. All eight services get a file.

**Never:** Document `/api/v1/testprobe` or any debug scaffolding. Document fields that would carry plaintext, private keys, or tokens. Add or re-bind endpoints, edit `contract.yaml`, the ADR, `checkstyle.xml`, or poms. Document actuator health endpoints as API operations (ADR §9 covers them).

**Decisions:** The gateway spec documents the routed public API (send, history, key publish/fetch) with schemas duplicated from the downstream specs, so one client-facing document covers `/api/v1`. All specs target OpenAPI 3.0.3.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| HAPPY_PATH | Any service | `src/main/resources/openapi.yaml` parses and declares `openapi`, `info`, `paths` | Invalid YAML fails the verification script |
| ERROR_CASE | Phase 0 shell | Valid spec with `paths: {}` and a description saying no endpoints exist yet | No invented paths |
| IDEMPOTENT_SEND | `POST /api/v1/messages` | `201` and `200` both return `SendMessageResponse`; `409` returns `Problem` | Spec contradicts ADR → review finding |
| HISTORY_BOUNDS | `GET /api/v1/conversations/{id}/messages` | `afterSeq`/`beforeSeq` exclusive, `wait` 0–30 requires `afterSeq`, `limit` 1–100 default 50 | Out-of-range values not shown as valid |

</frozen-after-approval>

## Code Map

- `services/gateway/src/main/resources/openapi.yaml` -- NEW; the routed public API at `http://localhost:8080` (send, history, key publish/fetch).
- `services/key-service/src/main/resources/openapi.yaml` -- NEW; `PUT /api/v1/users/{userId}/devices/{deviceId}/keys`, `GET /api/v1/users/{userId}/keys`.
- `services/message-service/src/main/resources/openapi.yaml` -- NEW; `POST /api/v1/messages`, `GET /api/v1/conversations/{conversationId}/messages`.
- `services/{user,conversation,notification,presence}-service/src/main/resources/openapi.yaml` and `services/retention-worker/src/main/resources/openapi.yaml` -- NEW; minimal shell specs.
- `services/key-service/src/main/java/io/phoenixseal/key/web/KeyBundleController.java` -- source of truth for the two key paths; do not change.
- `services/message-service/src/main/java/io/phoenixseal/message/web/SendController.java` -- send mapping, `Idempotency-Key` rule, `201`/`200`; do not change.
- `services/message-service/src/main/java/io/phoenixseal/message/web/HistoryController.java` -- history mapping and query validation; do not change.
- `libs/contracts/src/main/java/io/phoenixseal/contracts/**` -- DTO field names and types to mirror (`SendMessageRequest`, `Envelope`, `SendMessageResponse`, `MessagePage`, `MessageView`, `EnvelopeView`, `KeyBundle*`, `DeviceKeyBundle`, `SignedPreKeyView`, `OneTimePreKeyView`, `Problem`, `ProblemField`).
- `docs/adr/0002-api-event-and-envelope-conventions.md` -- normative shapes, statuses, error catalog, auth and correlation rules.
- `_bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml` -- machine-readable extraction source; must not be edited.
- `services/*/src/main/resources/application.yml` -- service names and ports for `info` and `servers`; gateway routes for its spec.
- `scripts/check-openapi.py` -- NEW; loads all eight specs with PyYAML and asserts required keys, path sets, and empty shell paths.

## Tasks & Acceptance

**Execution:**
- [x] `services/key-service/src/main/resources/openapi.yaml` -- write the two key operations with publish/fetch schemas, bearer auth, and the ADR problem catalog -- key API is the first message prerequisite.
- [x] `services/message-service/src/main/resources/openapi.yaml` -- write send and history operations with the idempotency contract, bounds, and page shapes -- the walking-skeleton public surface.
- [x] `services/gateway/src/main/resources/openapi.yaml` -- write the routed public API with the same operations and schemas as the key and message specs -- the client-facing entry point.
- [x] `services/user-service/src/main/resources/openapi.yaml` -- minimal valid shell spec -- satisfies "each service".
- [x] `services/conversation-service/src/main/resources/openapi.yaml` -- minimal valid shell spec -- satisfies "each service".
- [x] `services/notification-service/src/main/resources/openapi.yaml` -- minimal valid shell spec -- satisfies "each service".
- [x] `services/presence-service/src/main/resources/openapi.yaml` -- minimal valid shell spec -- satisfies "each service".
- [x] `services/retention-worker/src/main/resources/openapi.yaml` -- minimal valid shell spec -- satisfies "each service".
- [x] `scripts/check-openapi.py` -- load all eight files, assert `openapi: 3.0.3`, required info keys, the four gateway / two key / two message paths, and `paths: {}` for the shells -- gives the change a repeatable check.

**Acceptance Criteria:**
- Given the repository, when the verification script runs, then all eight `openapi.yaml` files parse and declare `openapi`, `info.title`, `info.version`, and a `paths` object.
- Given the key-service spec, when its paths are listed, then they are exactly `/api/v1/users/{userId}/devices/{deviceId}/keys` (PUT) and `/api/v1/users/{userId}/keys` (GET).
- Given the message-service spec, when send is inspected, then `201`, `200`, `400`, `401`, `403`, `404`, `409`, `413`, `415`, `500`, and `503` are declared with the ADR meanings, and history declares the four bounded query parameters.
- Given the gateway spec, then it declares the same four operations (send, history, key publish, key fetch) and its `servers` point at `http://localhost:8080`.
- Given a Phase 0 shell, then its spec has `paths: {}` and an `info.description` that says no endpoints are implemented yet.
- Given every spec, then `/api/v1/testprobe` and plaintext/private-key fields are absent.

## Implementation Notes


## Plan Change Log


## Review Triage Log

| # | Finding | Verdict | Evidence / Route |
|---|---------|---------|------------------|
| 1 | History paging in the specs does not match `HistoryService`; the newest row is dropped | high -> **defer** | `HistoryService` fetches `limit+1` rows descending, reverses them, then keeps `subList(0, limit)` (`HistoryService.java:69-71,95-97,167-173`), so 10 rows with `limit=3` return 7-9, not 8-10; ADR §5 requires the newest `limit` and a `beforeSeq` page ending at the newest below the cursor. Pre-existing story-9 code; the specs follow the ADR. |
| 2 | Message spec's 413 is unreachable and oversized ciphertext is actually 400; no whole-body guard exists | medium -> **defer** | `SendService.send` validates first (`SendService.java:78-83`); decoded ciphertext out of range becomes field code `too-large` on a 400 (`:358-364`). The 413 branch (`:116-119`) only fires above 4 MiB of serialized envelopes, unreachable with 100 valid envelopes (~2.3 MiB), and no `Content-Length` guard exists. ADR §2.3/§2.6 mandate 413; the spec follows the ADR. Pre-existing code divergence. |
| 3 | Key-service spec declares 413 but the service never emits it | medium -> **defer** | `KeyBundleService.publish` (`:51-106`) never checks the 4 MiB bound, and `GlobalProblemHandler` maps no exception to 413. ADR §2.8 requires the whole key body to obey the §2.6 bound; the spec follows the ADR. Pre-existing code divergence. |
| 4 | `BadRequest` descriptions promise a non-empty `errors[]`, but some 400s carry none | low -> **defer** | The more-than-200-unused-prekeys rejection throws 400 with `null` errors (`KeyBundleService.java:102-105`); ADR §6 requires `errors[]` present and non-empty for `validation-failed`. Spec follows the ADR; pre-existing code divergence. |
| 5 | Gateway spec claims gateway-originated 404/503 return the `Problem` schema | medium -> **patch** | The gateway has no Problem error handler: only `GatewaySharedSecretJwtFilter` writes one (`:59-81`), the servlet `GlobalProblemHandler` is excluded (`gateway/pom.xml:20-35`) and the component scan is `io.phoenixseal.gateway` only (`GatewayApplication.java:12`); it also has no datasource. No-route 404 and dead-route 503 use Spring's default body. Caused by this change's gateway text. |
| 6 | History cursors are `int64` in the spec but bound as `Integer` in the controller | medium -> **defer** | `HistoryController.java:29-33` binds `Integer` while `seq` is `bigint` and the response fields are int64; an out-of-range cursor raises a type mismatch that the catch-all handler turns into 500, not 400. Pre-existing story-9 code; the spec matches the stored type. |
| 7 | `check-openapi.py` tracebacks instead of listing failures on a broken `$ref` | low -> **rejected** | An uncaught `KeyError` still exits 1 and names the missing component, so no check is skipped; only the docstring's "list of failures" wording is unmet. The fix would add guards for a developer-only cosmetic case. |
| 8 | Plan Design Notes says "three routed operations" | **false** | Plan-only typo; the Code Map, acceptance criteria, checker, and gateway spec all use four operations. No code or behavioral defect. Corrected while logging. |

## Design Notes

Static YAML in `resources` keeps the specs versioned with the service and adds no runtime coupling; generated-at-runtime docs are a later option, not this change. Each file duplicates the `Problem` and envelope schemas rather than referencing a shared module, so a single file can be imported on its own. All files target OpenAPI 3.0.3 and use `nullable: true` for null-capable fields. The gateway duplicates the four routed operations so a client can generate from one public spec; the service specs remain the owning definitions, and any drift is a review finding. Error responses list the full ADR catalog, marking `429` as declared-but-not-emitted so clients see the stable set. The shell specs exist to make "one OAS per service" true without pretending those services have an API.

## Verification

**Commands:**
- `uv run --with pyyaml python scripts/check-openapi.py` -- expected: prints `openapi specs OK`, exit 0; any missing file, wrong version, or wrong path set exits non-zero.
- `.\mvnw.cmd -B -ntp checkstyle:check` -- expected: BUILD SUCCESS, 0 violations (no Java changes, gate stays green).
- `.\mvnw.cmd -B -ntp -DskipTests package` -- expected: BUILD SUCCESS.

**Manual checks:**
- Compare each operation's fields and status codes against `contract.yaml` and the owning controller; expect no extra or missing implemented endpoint.
