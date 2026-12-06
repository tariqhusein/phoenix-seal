# Review narrative: send and read an encrypted message end-to-end (issue #9)

Target: commit `9113eb49`, branch `feature/story-9-encrypted-message-skeleton` - "feat: send and read an encrypted message end-to-end (issue #9)"

A block is accepted only when you say so; work performed on a block does not itself mean it is accepted. All blocks below are unvisited (`☐`).

## Block 1 — Intent ☑ (accepted)

**Problem:** No service can send, receive, or page an encrypted message. The gateway, key service, and message service are Phase-0 shells (`@SpringBootApplication` plus an `application.yml`). There are no controllers, DTOs, migrations, or tests, so the encrypted walking skeleton's riskiest path (publish keys → send ciphertext → read history) is not proven end to end.

**Approach:** Implement the four wire contracts from ADR-0002 (send, history, publish keys, fetch keys) across gateway + key-service + message-service, with shared DTOs in `libs/contracts`, a correlation-ID filter in `libs/common`, Flyway schemas for `key_db` and `message_db`, Bouncy Castle XEdDSA verification in key-service, one Postgres transaction for send (idempotency + seq + insert + outbox row), keyset-paged history with caller-device envelope only, long-poll, RFC 7807 errors, and Testcontainers-backed integration tests plus an e2e-tagged smoke test.

Source: plan `story-send-and-read-an-encrypted-message-end-to-end-plan.md` `<frozen-after-approval>` Intent section, and the story ticket `story-send-and-read-an-encrypted-message-end-to-end.md` §Description/Requirements.

## Block 2 — Broad strokes ☑ (accepted)

Five entry points a reader would open first, in order:

1. [GatewaySharedSecretJwtFilter.java](`../../services/gateway/src/main/java/io/phoenixseal/gateway/GatewaySharedSecretJwtFilter.java`) - authenticates `/api/v1/**` with a shared-secret JWT (HS256), returns `401 unauthorized` `application/problem+json` on failure, never echoes the token.
2. [KeyBundleController.java](`../../services/key-service/src/main/java/io/phoenixseal/key/web/KeyBundleController.java`) — `PUT /api/v1/users/{userId}/devices/{deviceId}/keys` publish and `GET /api/v1/users/{userId}/keys` fetch.
3. [SendController.java](`../../services/message-service/src/main/java/io/phoenixseal/message/web/SendController.java`) — `POST /api/v1/messages` send entry; delegates to `SendService`.
4. [HistoryController.java](`../../services/message-service/src/main/java/io/phoenixseal/message/web/HistoryController.java`) — `GET /api/v1/conversations/{conversationId}/messages` keyset-paged history entry.
5. [SendService.java](`../../services/message-service/src/main/java/io/phoenixseal/message/service/SendService.java`) — the one-transaction send: allocate seq, insert message + outbox row, idempotency replay/conflict.

This change spans five libraries/services. A sequence diagram of the whole change is saved at `send-flow.mmd` (Draw move, Block 1). Would you like any block redrawn?

## Slice: Shared contracts & cross-cutting ☑ (accepted)

Shared wire shapes and cross-cutting concerns live in two libraries so the two services cannot disagree about bounds or error shape.

- [libs/contracts message DTOs](`../../libs/contracts/src/main/java/io/phoenixseal/contracts/message/`) — `SendMessageRequest`, `SendMessageResponse`, `Envelope`, `MessageView`, `MessagePage` (send/history wire shapes per ADR-0002 §2).
- [libs/contracts key DTOs](`../../libs/contracts/src/main/java/io/phoenixseal/contracts/key/`) — `KeyBundlePublishRequest`, `KeyBundleResponse`, `DeviceKeyBundle`, `SignedPreKeyView`, `OneTimePreKeyView` (key bundle wire shapes per §2.8–§2.9).
- [libs/contracts problem](`../../libs/contracts/src/main/java/io/phoenixseal/contracts/problem/`) — `Problem`, `ProblemField` (RFC 7807 `application/problem+json`, not Spring's `ProblemDetail`).
- [libs/contracts event](`../../libs/contracts/src/main/java/io/phoenixseal/contracts/event/`) — `EventEnvelope<T>`, `MessageCreatedV1` (broker event envelope per §8; #9 writes the outbox row, #10 publishes).
- [libs/common web](`../../libs/common/src/main/java/io/phoenixseal/common/web/`) - `CorrelationIdOncePerRequestFilter`, `SharedSecretJwtAuthenticationFilter`, `GlobalProblemHandler`, `RequestRejectedException` (correlation ID, shared-secret JWT auth, RFC 7807 mapping).
- [libs/common security](`../../libs/common/src/main/java/io/phoenixseal/common/security/`) — `SharedSecretJwtValidator` (HS256 signature + issuer/expiry/claims validation).

## Slice: Key service ☑ (accepted)

Publishes and fetches public key bundles; verifies signed-prekey signatures with Bouncy Castle before storing.

- [KeyBundleController.java](`../../services/key-service/src/main/java/io/phoenixseal/key/web/KeyBundleController.java`) — publish (`PUT`) and fetch (`GET`) endpoints.
- [KeyBundleService.java](`../../services/key-service/src/main/java/io/phoenixseal/key/service/KeyBundleService.java`) — validation, ownership check (`sub == userId`), XEdDSA verification, upsert of signed prekey, append one-time prekeys, the ≤200 unused-prekey cap.
- [XEdDsaVerifier.java](`../../services/key-service/src/main/java/io/phoenixseal/key/crypto/XEdDsaVerifier.java`) — Montgomery→Edwards conversion + Bouncy Castle `Ed25519.verify` (ADR-0002 §2.8.1, AD-11).
- [Flyway V1__key_store.sql](`../../services/key-service/src/main/resources/db/migration/V1__key_store.sql`) — `device_keys`, `signed_prekeys`, `one_time_prekeys` with `CHECK` constraints.
- [KeyServiceApplication.java](`../../services/key-service/src/main/java/io/phoenixseal/key/KeyServiceApplication.java`) — main class, component scan.

## Slice: Message service ☑ (accepted)

Sends ciphertext envelopes in one Postgres transaction and serves keyset-paged history.

- [SendController.java](`../../services/message-service/src/main/java/io/phoenixseal/message/web/SendController.java`) — `POST /api/v1/messages` entry.
- [HistoryController.java](`../../services/message-service/src/main/java/io/phoenixseal/message/web/HistoryController.java`) — `GET /api/v1/conversations/{conversationId}/messages` entry.
- [SendService.java](`../../services/message-service/src/main/java/io/phoenixseal/message/service/SendService.java`) — validation, membership check, seq increment, canonical `request_hash`, message+outbox insert, `DataIntegrityViolationException` → replay/conflict.
- [IdempotencyHandler.java](`../../services/message-service/src/main/java/io/phoenixseal/message/service/IdempotencyHandler.java`) — replay (200, original row) vs conflict (409, nothing written).
- [HistoryService.java](`../../services/message-service/src/main/java/io/phoenixseal/message/service/HistoryService.java`) — keyset paging ascending, caller-device envelope only, `wait` long-poll deadline.
- [Flyway V1__message_store.sql](`../../services/message-service/src/main/resources/db/migration/V1__message_store.sql`) — `conversation_ref`, `conversation_member_ref`, `conversation_sequences`, `messages`, `outbox`.
- [DevSeedData.java](`../../services/message-service/src/main/java/io/phoenixseal/message/seed/DevSeedData.java`) — dev-profile seed: conversation + members (users …0011/…0021, devices …0111/…0112/…0211; non-member …0031).

## Slice: Tests ☐

Terminates the dev JWT, assigns/echoes the correlation ID, and routes `/api/v1/**` to key-service (8081) and message-service (8084).

- [GatewaySharedSecretJwtFilter.java](`../../services/gateway/src/main/java/io/phoenixseal/gateway/GatewaySharedSecretJwtFilter.java`) - shared-secret JWT auth filter.
- [GatewayCorrelationIdFilter.java](`../../services/gateway/src/main/java/io/phoenixseal/gateway/GatewayCorrelationIdFilter.java`) — correlation-ID adopt/generate/echo filter.
- [GatewayApplication.java](`../../services/gateway/src/main/java/io/phoenixseal/gateway/GatewayApplication.java`) — main class, component scan scoped to `io.phoenixseal.gateway`.
- [application.yml](`../../services/gateway/src/main/resources/application.yml`) — WebFlux routes, probes enabled, details hidden, `PHOENIXSEAL_DEV_JWT_SECRET`.
- [GatewayIntegrationTest.java](`../../services/gateway/src/test/java/io/phoenixseal/gateway/GatewayIntegrationTest.java`) — context loads, routes present, liveness/readiness UP.

## Slice: Tests ☐

Testcontainers integration tests (default Surefire run) plus one e2e-tagged test (excluded from default run).

- [KeyBundleIntegrationTest.java](`../../services/key-service/src/test/java/io/phoenixseal/key/KeyBundleIntegrationTest.java`) — publish/fetch bundles against real Postgres + Flyway.
- [MessageServiceIntegrationTest.java](`../../services/message-service/src/test/java/io/phoenixseal/message/MessageServiceIntegrationTest.java`) — send idempotency, seq ordering, history paging, caller-device envelope, long-poll cursor echo.
- [SharedSecretJwtValidatorTest.java](`../../services/key-service/src/test/java/io/phoenixseal/key/SharedSecretJwtValidatorTest.java`) — HS256 signature/issuer/expiry/claims unit tests (no Testcontainers).
- [XEdDsaVerifierTest.java](`../../services/key-service/src/test/java/io/phoenixseal/key/XEdDsaVerifierTest.java`) — known-answer vectors: valid, flipped message, flipped signature, non-canonical `u`.
- [E2eSmokeTest.java](`../../services/message-service/src/test/java/io/phoenixseal/message/E2eSmokeTest.java`) — `@Tag("e2e")` two-device journey through the gateway at `localhost:8080`; exactly one `message.created.v1` on Redpanda.

## Periphery ☑ (accepted)

Docs, build registration, and small enablers — references only:

- [pom.xml](`../../pom.xml`) — Bouncy Castle `bcprov-jdk18on` 1.87 in `dependencyManagement`; `surefire.excludedGroups=e2e`.
- [services/gateway/pom.xml](`../../services/gateway/pom.xml`) — excludes `spring-boot-starter-web` and `spring-boot-starter-jdbc` from `libs/common` (WebFlux gateway; MVC/JDBC would break context load).
- [META-INF/spring/.../AutoConfiguration.imports](`../../META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`) — 12 auto-configuration imports.
- [infra/compose/README.md](`../../infra/compose/README.md`) — removed stale "idempotency support" from the Redis line (idempotency is Postgres-only, ADR-0002 §3.2).

---
State: Block 1 accepted (`☑`); all other blocks unvisited (`☐`). Current block: Block 2 — Broad strokes.