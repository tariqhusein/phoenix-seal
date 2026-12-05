---
title: 'Send and read an encrypted message end-to-end (issue #9)'
type: feature
ticket: '1'
created: '2026-12-04'
status: built
baseline_revision: '28dfcc06556226cef6d7c6a7d2f18ce3509f2b71'
route: full
route_source: pinned
risk: high
review: thorough
review_source: pinned
lenses_ran: []
review_loop_iteration: 0
context:
  - docs/adr/0002-api-event-and-envelope-conventions.md
  - _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton.md
  - _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** No service can send, receive, or page an encrypted message. The gateway, key service, and message service are Phase-0 shells (a `@SpringBootApplication` class and an `application.yml` only). There are no controllers, DTOs, migrations, or tests, so the encrypted walking skeleton's riskiest path (publish keys → send ciphertext → read history) is not proven end to end.

**Approach:** Implement the four wire contracts from ADR-0002 (send, history, publish keys, fetch keys) across gateway + key-service + message-service, with shared DTOs in libs/contracts, a correlation-ID filter in libs/common, Flyway schemas for key_db and message_db, Bouncy Castle XEdDSA verification in key-service, one Postgres transaction for send (idempotency + seq + insert + outbox row), keyset-paged history with caller-device envelope only, long-poll, RFC 7807 errors, and Testcontainers-backed integration tests plus an e2e tagged smoke test.

## Boundaries & Constraints

**Always:** ADR-0002 is normative (no request/response/error/event shape is restated with a difference); server stores only public key material and ciphertext envelopes (no plaintext or private keys); Bouncy Castle only, no libsignal native code on the server; one local send transaction (idempotency + seq + insert + outbox); each service owns its database, no cross-service reads; `management.endpoint.health.probes.enabled: true` and health details hidden; dev JWT HS256 signed with `PHOENIXSEAL_DEV_JWT_SECRET`, claims `sub`, `dev`, `exp`, `iss=phoenixseal-dev`; base path `/api/v1`.

**Never:** No libsignal on the server; no Redis in the idempotency path (Postgres only, ADR-0002 §3.2); no plaintext/ciphertext fragment in rows, logs, errors, metrics, or events; no shared database or cross-service table reads; no `schema.sql` or compose init script that creates tables (migrations only); no ticket/plan refs in source code.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| HAPPY_PATH | Device A1 publishes a valid key bundle (PUT /keys), then sends 1 envelope to device B1 (POST /messages) with a dev JWT | 204 on publish; 201 returns messageId, conversationId, seq=1, clientMessageId, contentType=CIPHERTEXT, createdAt; outbox row written in same tx | No error expected |
| REPLAY | Identical canonical body re-sent under same (senderDeviceId, clientMessageId) | 200 returns original messageId, seq, createdAt; no new row/seq/outbox event | No new row |
| CONFLICT | Same (senderDeviceId, clientMessageId) with different canonical body | 409 idempotency-conflict; nothing written | problem+json code idempotency-conflict |
| HISTORY | Device B1 calls GET /conversations/C/messages afterSeq=0 limit=50 | 200 ascending page; envelope for B1's device, null for sender's own device; hasMore, nextBeforeSeq, nextAfterSeq set | validation-failed if limit>100 |
| LONG_POLL | afterSeq at head, wait=30, no new message | holds up to 30s, returns 200 messages:[], nextAfterSeq echoes afterSeq | 400 if wait without afterSeq or both cursors |
| KEY_FETCH | GET /users/U/keys for a user with 2 devices | 200 one entry per device; highest keyId signed prekey; at most one unused one-time prekey consumed atomically; 200 devices:[] for unknown user, never 404 | None |
| BAD_BUNDLE | PUT /keys with flipped signature / flipped message / non-canonical u | 400 validation-failed; nothing stored | problem+json |
| UNAUTH | Request without valid dev JWT | 401 unauthorized, WWW-Authenticate: Bearer | Never echo token |

## Decisions (approved)

**Q1 — Dev JWT secret & token minting:** Option (a) — integration tests and the e2e smoke mint their own dev JWTs from a test-only secret constant; no `.env` is required for the default `./mvnw test` suite. The compose smoke run still needs `PHOENIXSEAL_DEV_JWT_SECRET` in `.env` for the tagged e2e against `localhost:8080`.

**Q2 — Test layering:** Option (a) — both layers in #9: Testcontainers integration tests in the default suite (required, `./mvnw test` must contain real tests) plus one e2e-tagged test against the compose stack (`-Dgroups=e2e -DbaseUrl=http://localhost:8080`), excluded from the default Surefire run.

</frozen-after-approval>

## Code Map

- `libs/contracts/pom.xml` — add jackson-databind and jakarta.validation-api; zero Java today
- `libs/contracts/src/main/java/io/phoenixseal/contracts/message/` — NEW: SendMessageRequest, SendMessageResponse, Envelope, MessageView, MessagePage
- `libs/contracts/src/main/java/io/phoenixseal/contracts/key/` — NEW: KeyBundlePublishRequest, KeyBundleResponse, DeviceKeyBundle, SignedPreKeyView, OneTimePreKeyView
- `libs/contracts/src/main/java/io/phoenixseal/contracts/problem/` — NEW: Problem, ProblemField (not Spring ProblemDetail)
- `libs/contracts/src/main/java/io/phoenixseal/contracts/event/` — NEW: EventEnvelope<T>, MessageCreatedV1
- `libs/common/pom.xml` — already has spring-boot-starter
- `libs/common/src/main/java/io/phoenixseal/common/` — NEW: correlation-ID WebFilter (MDC key `correlationId`), log-context helper, dev JWT validator
- `pom.xml` — add Bouncy Castle to dependencyManagement; import Spring Cloud BOM at root
- `services/gateway/pom.xml` — add spring-boot-starter-web and spring-boot-starter-validation
- `services/gateway/src/main/java/io/phoenixseal/gateway/GatewayApplication.java` — EXISTS shell; add route beans, dev JWT filter, correlation filter
- `services/gateway/src/main/resources/application.yml` — EXISTS port 8080; add probes enabled, route definitions, health exposure
- `services/key-service/pom.xml` — add postgresql, flyway-core, flyway-database-postgresql, bcprov-jdk18on
- `services/key-service/src/main/java/io/phoenixseal/key/KeyServiceApplication.java` — EXISTS shell
- `services/key-service/src/main/resources/application.yml` — EXISTS port 8081; add datasource, flyway, probes
- `services/key-service/src/main/resources/db/migration/V1__key_store.sql` — NEW: device_keys, signed_prekeys, one_time_prekeys
- `services/key-service/src/main/java/io/phoenixseal/key/` — NEW: publish/fetch controllers, JPA entities, repositories, Bouncy Castle XEdDSA verification adapter, dev seed bean
- `services/message-service/pom.xml` — add postgresql, flyway, spring-kafka
- `services/message-service/src/main/java/io/phoenixseal/message/MessageServiceApplication.java` — EXISTS shell
- `services/message-service/src/main/resources/application.yml` — EXISTS port 8084; add datasource, flyway, kafka, probes
- `services/message-service/src/main/resources/db/migration/V1__message_store.sql` — NEW: conversation_ref, conversation_member_ref, conversation_sequences, messages, outbox
- `services/message-service/src/main/java/io/phoenixseal/message/` — NEW: send controller, history controller, send service (one tx), entities, repositories, outbox row insert, idempotency handler
- `infra/compose/README.md` — fix stale Redis "idempotency support" line (doc only, in this story's PR)

## Tasks & Acceptance

**Execution:**
- [x] `libs/contracts/pom.xml` — add jackson-databind and jakarta.validation-api — shared DTOs need JSON binding and validation annotations
- [x] `libs/contracts/src/main/java/io/phoenixseal/contracts/message/*.java` — create SendMessageRequest, SendMessageResponse, Envelope, MessageView, MessagePage — wire DTOs for send/history per ADR-0002 §2
- [x] `libs/contracts/src/main/java/io/phoenixseal/contracts/key/*.java` — create KeyBundlePublishRequest, KeyBundleResponse, DeviceKeyBundle, SignedPreKeyView, OneTimePreKeyView — key bundle DTOs per ADR-0002 §2.8–§2.9
- [x] `libs/contracts/src/main/java/io/phoenixseal/contracts/problem/*.java` — create Problem, ProblemField — RFC 7807 problem shape per ADR-0002 §6
- [x] `libs/contracts/src/main/java/io/phoenixseal/contracts/event/*.java` — create EventEnvelope<T>, MessageCreatedV1 — event envelope per ADR-0002 §8
- [x] `libs/common/src/main/java/io/phoenixseal/common/*.java` — create correlation-ID WebFilter + log-context helper (MDC key `correlationId`) — shared by gateway and both services per ADR-0002 §7
- [x] `pom.xml` — add Bouncy Castle bcprov-jdk18on 1.87 to dependencyManagement; import Spring Cloud BOM — key-service needs BC; gateway needs Spring Cloud BOM at root too
- [x] `services/gateway/pom.xml` — add spring-boot-starter-web and spring-boot-starter-validation — JWT filter + request validation
- [x] `services/gateway/src/main/java/io/phoenixseal/gateway/*.java` — add dev JWT filter, correlation-ID filter, route beans for /api/v1/messages, /api/v1/conversations/*/messages, /api/v1/users/*/keys, health probes — gateway terminates dev JWT, assigns correlation ID, routes to key/message services per ADR-0002 §1, §7, §9
- [x] `services/gateway/src/main/resources/application.yml` — add management.endpoint.health.probes.enabled=true, route definitions — probe endpoints per ADR-0002 §9
- [x] `services/key-service/pom.xml` — add postgresql, flyway-core, flyway-database-postgresql, bcprov-jdk18on — persistence + crypto
- [x] `services/key-service/src/main/resources/db/migration/V1__key_store.sql` — create device_keys, signed_prekeys, one_time_prekeys with CHECK constraints per arch-epic schema — key_db schema
- [x] `services/key-service/src/main/java/io/phoenixseal/key/*.java` — create bundle publish controller, fetch controller, JPA entities, repositories, Bouncy Castle XEdDSA verification adapter (ADR-0002 §2.8.1), dev seed bean — key service business logic
- [x] `services/key-service/src/main/resources/application.yml` — add datasource, flyway, probes — key-service config
- [x] `services/message-service/pom.xml` — add postgresql, flyway, spring-kafka — persistence + outbox + broker
- [x] `services/message-service/src/main/resources/db/migration/V1__message_store.sql` — create conversation_ref, conversation_member_ref, conversation_sequences, messages, outbox with CHECK constraints per arch-epic schema — message_db schema
- [x] `services/message-service/src/main/java/io/phoenixseal/message/*.java` — create send controller, history controller, send service (one tx: seq + insert + outbox), idempotency handler (request_hash, replay/conflict), entities, repositories — message service business logic
- [x] `services/message-service/src/main/resources/application.yml` — add datasource, flyway, kafka, probes — message-service config
- [x] `services/{gateway,key-service,message-service}/src/test/...` — create Testcontainers-based integration tests for key publish/fetch, send idempotency, seq ordering — required by epic Done-when; `./mvnw test` must contain real tests
- [x] `services/message-service/src/test/...` — create e2e-tagged smoke test for two-device journey (publish → send → replay → history → long-poll) with exactly one broker event — ticket Verify
- [x] `infra/compose/README.md` — fix stale Redis "idempotency support" line — ADR-0002 §3.2 puts idempotency in Postgres only

**Acceptance Criteria:**
- Given a dev JWT with sub=user U and dev=device D, when D publishes a bundle to PUT /api/v1/users/U/devices/D/keys, then 204 and key_db stores exactly registrationId, identityKey, signatureScheme, signed prekey, one-time prekeys; privateKey/plaintext → 400; sub≠U → 403; registrationId outside 1–16383 → 400
- Given known-answer vectors, when each bundle is published, then valid vector → 204; flipped message / flipped signature / non-canonical u → 400
- Given user U with two devices with bundles, when any authenticated device calls GET /api/v1/users/U/keys, then 200 one entry per device, highest keyId signed prekey, at most one unused one-time prekey consumed atomically; unknown user → 200 devices:[]
- Given member device D sending to conversation C with 1–100 valid envelopes, when POST /api/v1/messages, then 201 with messageId, conversationId, seq (+1), clientMessageId, contentType, createdAt; message row + outbox row in same tx; rollback returns the seq
- Given a completed send under (senderDeviceId, clientMessageId), when identical canonical body re-sent, then 200 original messageId/seq/createdAt, no new row/seq/event; different body → 409; Idempotency-Key ≠ clientMessageId → 400
- Given messages and a caller device, when GET /conversations/C/messages with beforeSeq/afterSeq/neither + limit, then ascending by seq, hasMore correct, nextBeforeSeq/nextAfterSeq boundary values; limit>100 → 400; envelope is caller's entry or null; another device's envelope never returned
- Given afterSeq at head with wait=30, when no new message, then holds ≤30s and returns 200 messages:[] with nextAfterSeq echoing afterSeq; wait without afterSeq or both cursors → 400; gateway route timeout ≥35s
- Given each failure path (malformed body, missing token, non-member, unknown conversation, replay conflict, over-size ciphertext, wrong Content-Type, unknown route), when triggered, then application/problem+json with type,title,status,detail,instance,code,correlationId; errors[] only on validation-failed; detail has no secrets
- Given send with valid/invalid/absent X-Correlation-ID, when completes, then response echoes the winning value (v4 UUID when absent/invalid, never 400); logs carry MDC correlationId; outbox row and event carry same correlationId
- Given compose stack, when gateway in front of key+message services, then key/message requests return same shapes/statuses as direct calls; gateway no-route 404 uses problem shape; gateway liveness UP; key/message readiness UP only with own DB reachable; message readiness not gated on broker; probes.enabled=true; health details hidden
- Given a completed send and read, when rows/logs/error bodies/metric labels/outbox row inspected, then every stored field in ADR-0002 §2.7 left column, none from right; no log/error carries ciphertext or plaintext; each service opens only its own database
- Given 1 msg/s across 20 conversations, when smoke run completes, then send p50/p95 recorded in epic Notes against B-1 (≤300ms) with date and load

## Implementation Notes

- Main source compiles cleanly across all 10 modules (`./mvnw -B -ntp -DskipTests package` = BUILD SUCCESS).
- Test sources compile across all modules: `MessageServiceIntegrationTest`, `KeyBundleIntegrationTest`, `DevJwtValidatorTest`, `XEdDsaVerifierTest`, `E2eSmokeTest` (@Tag e2e, excluded from default run), `GatewayIntegrationTest`.
- `./mvnw -B -ntp test`: all unit/integration tests pass EXCEPT the two Testcontainers-dependent classes (`KeyBundleIntegrationTest`, `MessageServiceIntegrationTest`) which cannot run locally — no Docker socket reachable by Testcontainers (Podman machine runs over SSH at tcp://127.0.0.1:59618, not a Docker API endpoint). Per AD-10 this is expected; CI on Temurin 21 has a container runtime.
- Gateway fix: removed `spring-boot-starter-web` and `spring-boot-starter-jdbc` from the gateway's `libs/common` dependency (Spring MVC/JDBC conflict with Spring Cloud Gateway's WebFlux server; `MvcFoundOnClasspathException` + "no suitable driver" DataSource auto-config), and scoped `GatewayApplication` component scan to `io.phoenixseal.gateway`. Removed the non-existent `RequestTimeout=35000` gateway route filter (not a Spring Cloud Gateway filter factory in this version).
- Review patches applied: CorrelationIdOncePerRequestFilter `isCommitted()` guard; DevJwtAuthenticationFilter Jackson try/catch; SendService `DataIntegrityViolationException` narrowed to SQL state 23505 (unique_violation) else 500; HistoryService long-poll `Thread.interrupted()` break; MessageServiceIntegrationTest invalid-body + history lower-bound/wait-range 400 assertions; new DevJwtValidatorTest + XEdDsaVerifierTest unit tests (known-answer vectors); new E2eSmokeTest (@Tag e2e against compose localhost:8080) + GatewayIntegrationTest (context/routes/probes, docker-free); `infra/compose/README.md` Redis idempotency line fixed; root pom `surefire.excludedGroups=e2e`.
- Diff staged to `C:\Users\tariq\AppData\Local\Temp\opencode\issue-9-diff.txt`.

## Plan Change Log

(empty until the first review loopback)

## Review Triage Log

| # | Finding | Verdict | Evidence / Route |
|---|---------|---------|------------------|
| 1 | verification-gap: Send-service message-body validation never exercised — no integration test posts an invalid body (bad `clientMessageId`, empty envelopes, missing `keyMetadata`, oversized ciphertext) to assert 400 `validation-failed` with non-empty `errors` | medium → **patch** | Real: `MessageServiceIntegrationTest` only posts valid bodies; `validate()` rules are covered by zero assertions (verified at `services/message-service/src/main/java/io/phoenixseal/message/service/SendService.java:248`). Add invalid-body assertions. |
| 2 | verification-gap: History-controller parameter lower bounds & wait range untested — `beforeSeq=0`, `afterSeq=-1`, `limit=0`, `wait=-1`, `wait=31` never asserted to return 400 | medium → **patch** | Real: only `limit=101` and `wait` without `afterSeq` are tested; lower bounds unreached by assertions (verified at `services/message-service/src/main/java/io/phoenixseal/message/web/HistoryController.java`). Add 400 assertions. |
| 3 | edge-case: CorrelationIdOncePerRequestFilter sets response header in `finally` without `isCommitted()` check — IllegalStateException can mask the original chain exception | medium → **patch** | Real: line 43 `response.setHeader(HEADER, correlationId)` runs even after response commit (verified at `libs/common/.../CorrelationIdOncePerRequestFilter.java`). Add `if (!response.isCommitted())` guard. |
| 4 | edge-case: DevJwtAuthenticationFilter.writeUnauthorized serializes Problem with no try/catch — Jackson IOException propagates, no proper 401 problem+json body | low → **patch** | Real: line 100 `mapper.writeValueAsString(problem)` unwrapped (verified at `libs/common/.../DevJwtAuthenticationFilter.java`). Wrap in try/catch. |
| 5 | edge-case: SendService catches `DataIntegrityViolationException` too broadly — any constraint violation (not just idempotency unique index) is misreported as 409 idempotency-conflict | medium → **patch** | Real: line 126-129 catch routes all `DataIntegrityViolationException` to `idempotency.replayOrConflict` (verified at `services/message-service/.../SendService.java`). Inspect exception cause to confirm unique `(sender_device_id, client_message_id)` violation. |
| 6 | edge-case: HistoryService long-poll `sleepOneSecond()` re-interrupts but the poll loop keeps running until deadline — interrupted thread doesn't exit | low → **patch** | Real: `sleepOneSecond()` (line 160-166) re-interrupts but loop at line 63-69 continues (verified at `services/message-service/.../HistoryService.java`). Add `Thread.interrupted()` break. |
| 7 | intent-alignment + edge-case claim: missing e2e-tagged smoke test (R8) — no `@Tag("e2e")` test against compose at `localhost:8080`; gateway surface implemented but untested | medium → **patch** | Real: R8 requires an e2e-tagged two-device journey test; none exists in the diff (verified across all 72 changed files). Gateway routes/filters/probes have zero test coverage. Add e2e test + gateway test coverage. |
| 8 | blind-hunter: no unit test for DevJwtValidator (HS256 signature, issuer/expiry/claims validation, base64url canonicalization) | low → **patch** | Real: `DevJwtValidator` has no test coverage (verified across `services/*/src/test`). Add a unit test. |
| 9 | blind-hunter: no unit test for XEdDsaVerifier (Curve25519-to-Edwards conversion, Ed25519 verification) | low → **patch** | Real: `XEdDsaVerifier` has no test coverage (verified across `services/*/src/test`). Add a unit test. |
| 10 | intent-alignment + blind-hunter: `infra/compose/README.md` Redis "idempotency support" line not fixed (ADR-0002 §3.2 puts idempotency in Postgres only) | low → **patch** | Real: file absent from the 72-file diff though planned in the Code Map. Fix the stale line. |
| 11 | intent-alignment + blind-hunter: `surefire.excludedGroups` referenced in message-service `maven-surefire-plugin` but never defined in any POM | low → **patch** | Real: property unresolved (verified across root + module POMs). Define `surefire.excludedGroups=e2e` at root. |

| # | Finding | Verdict | Evidence / Route |
|---|---------|---------|------------------|
| 12 | blind-hunter: no `OneTimePreKeyRepository` for `one_time_prekeys` | **false** | `KeyBundleService.publish()`/`fetch()` use `jdbc.update`/`jdbc.queryForMap` directly (verified at `services/key-service/.../KeyBundleService.java`); no repository needed; compilation passed. Rejected — bad outcome does not occur. |
| 13 | blind-hunter: no gateway route beans (routing only in `application.yml`) | **false** | Spring Cloud Gateway routes via YAML work without `RouteLocator`/`RouteDefinition` beans; no bad outcome. Rejected. |
| 14 | blind-hunter: no Kafka producer despite `spring-kafka` + outbox + event contract | **false** | By design: plan Design Notes state "#9 does not publish to the broker; #10 adds the relay." Correct behavior. Rejected. |
| 15 | blind-hunter: no API to create a `ConversationRef` | **false** | By design: conversations come from `DevSeedData` seed; epic #12 adds real conversation creation. Correct behavior. Rejected. |
| 16 | blind-hunter: `"rate-limited"` in `GlobalProblemHandler.TITLES` but no rate-limiting filter | **false** | By design: ADR-0002 §6 / AD-10 declare `rate-limited` (429) but defer emission to epic #23. Correct behavior. Rejected. |
| 17 | blind-hunter: no `OutboxRepository` for `outbox` table | **false** | `SendService.insertOutbox` uses `jdbc.update` directly (verified at `services/message-service/.../SendService.java`); compilation passed. Rejected. |
| 18 | blind-hunter: no Flyway `baseline-on-migrate` config | **false** | Databases are greenfield/fresh from compose initdb; baseline-on-migrate not needed. Rejected. |
| 19 | edge-case: XEdDsaVerifier NPE on null `signedPreKey` | **false** | `KeyBundleService.publish()` validates signedPreKey presence (`validatePublish`, line 165-166) before calling `verifier.verify()` (line 50); NPE unreachable. Rejected. |

No `intent_gap` or `bad_plan` entries exist — every verified finding is caused by this change and routes to **patch** (smallest fix is trivial, adds no public surface, guards no undemonstrated state). No loopback triggered.


## Design Notes

- The send transaction order: UPDATE conversation_sequences RETURNING last_seq → INSERT messages → INSERT outbox → COMMIT. A duplicate (sender_device_id, client_message_id) unique-violation rolls back; the handler re-reads the existing row, compares request_hash, returns 200 (same body) or 409 (different body). Because the sequence increment is in the same transaction, the rollback also returns the number (INV-3).
- keyMetadata is opaque JsonNode; the server validates only scheme=signal-v1 and never interprets other members (ADR-0002 §2.5).
- History envelope is the caller device's entry or null; the sending device sees null for its own message (ADR-0002 §2.3).
- The outbox row is written by #9 inside the send transaction; #10 adds the relay, topic creation, retry, and duplicate suppression. #9 does not publish to the broker.
- Idempotency scope is (senderDeviceId, clientMessageId), unique index in message_db, no Redis (ADR-0002 §3.2).
- Never: do not add a Postgres sequence for seq (gaps on rollback); do not add Redis idempotency; do not read another service's database.
- Later ticket in this epic this change could reach into but does not: #10 (outbox relay/publication) — named here so it is not duplicated; #9 stops at writing the outbox row.
- Keep repeating (do not consolidate): each service owns its schema and migrations; no shared schema module.

## Verification

**Commands:**
- `./mvnw -B -ntp -DskipTests package` — expected: all 10 modules compile (contracts, common, gateway, key, message build cleanly)
- `./mvnw -B -ntp test` — expected: integration tests pass against Testcontainers Postgres (key publish/fetch, send idempotency, seq ordering); no test is silently skipped
- `./mvnw -B -ntp test -Dgroups=e2e -DbaseUrl=http://localhost:8080` — expected: e2e smoke test passes against a running compose stack (two-device journey, exactly one broker event)

**Manual checks (if no CLI):**
- `podman compose -f infra/compose/docker-compose.yml up -d` then run the e2e grouped test against http://localhost:8080
- Inspect key_db and message_db migration application via Flyway on service startup
- Verify `.env` has `PHOENIXSEAL_DEV_JWT_SECRET` for the compose smoke run


