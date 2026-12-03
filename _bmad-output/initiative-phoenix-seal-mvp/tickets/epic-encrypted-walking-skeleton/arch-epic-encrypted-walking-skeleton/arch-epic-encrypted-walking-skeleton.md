---
title: "Encrypted walking skeleton — epic technical design"
template: arch-epic
version: 1.0.0
status: complete
created: "2026-12-02"
updated: "2026-12-03"
sources:
  - phoenix-seal-gad.md
  - docs/adr/0001-initial-architecture.md
  - docs/adr/0002-api-event-and-envelope-conventions.md
  - _bmad-output/initiative-phoenix-seal-mvp/initiative-phoenix-seal-mvp.md
  - _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
  - _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/tickets/story-api-event-and-adr-conventions-are-written-down.md
  - _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/tickets/story-send-and-read-an-encrypted-message-end-to-end.md
  - _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/tickets/story-message-creation-reaches-the-broker-through-the-outbox.md
  - _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/tickets/story-the-repository-enforces-its-own-baseline.md
  - pom.xml, services/gateway/pom.xml, services/key-service/pom.xml, services/message-service/pom.xml
  - infra/compose/docker-compose.yml, infra/compose/initdb/001-create-databases.sql
---

# Encrypted walking skeleton — epic technical design

## Table of Contents

- [Context and inherited spine](#context-and-inherited-spine)
- [Codebase grounding](#codebase-grounding)
- [Story seam contracts](#story-seam-contracts)
- [Data schema and migrations](#data-schema-and-migrations)
- [Component and state flows](#component-and-state-flows)
- [AI and probabilistic boundaries](#ai-and-probabilistic-boundaries)
- [Invariants and decisions](#invariants-and-decisions)
- [Stack](#stack)
- [Spine impact and deferred](#spine-impact-and-deferred)
- [Open questions](#open-questions)

## Context and inherited spine

This design covers [epic #7, Encrypted walking skeleton](../epic-encrypted-walking-skeleton.md) — its outcome, `Done when`, and boundaries, and nothing past them. It covers requirement R1 of the [PhoenixSeal MVP initiative](../../../initiative-phoenix-seal-mvp.md): a device publishes public key material and sends a ciphertext envelope that another device reads back in order, idempotently, with one event on the broker.

**No parent architecture spine exists.** This is the first architecture document in the project, so the compact paradigm is stated here and is binding on this epic only:

- **Paradigm:** REST commands and queries through one gateway; a local transaction per command; integration through a transactional outbox. No synchronous service-to-service calls inside the send path.
- **Operational boundary:** local compose only. No Kubernetes, no service mesh, no managed cloud dependency in this epic.
- **Telemetry hook:** `X-Correlation-ID` plus the actuator health groups below. OpenTelemetry, metrics aggregation, and log shipping belong to epic #23.
- **Altitude:** three of the eight services are in play — gateway, key, message. The other five keep their shells.

Binding inherited decisions, cited by short handle and original id:

| Handle | Id | Source |
|---|---|---|
| Client-side E2E; server never sees plaintext or private keys | D-015 | [GAD](../../../../../phoenix-seal-gad.md) §11.2, [ADR-0001](../../../../../docs/adr/0001-initial-architecture.md) |
| Multi-device from day one; per-device envelopes and cursors | D-014 | GAD §3 |
| Bouncy Castle on the server; no libsignal native code | D-017 | GAD §3, §11.1 |
| `libsignal-client` and its AGPL acceptance remain open | D-016, Q-009 | GAD §15 |
| Base path `/api/v1`; keyset pagination by `seq`; long-poll `afterSeq` + `wait` | — | GAD §10 |
| Send is one local transaction: idempotency + `seq` + insert + outbox | — | GAD §8.3, §9.1 |
| Database per service; no cross-service reads | — | ADR-0001 |
| Group limit 20 | D-012 | GAD §3 |
| `main` is PR-only | D-021 | GAD §3 |

The wire contract is not restated here. It is [ADR-0002: API, Event, and Ciphertext Envelope Conventions](../../../../../docs/adr/0002-api-event-and-envelope-conventions.md), `Proposed`, and every decision below names the ADR section that carries its normative text. `contract.yaml` beside this file is the machine-readable mirror of that ADR.

### Epic-level invariants

No parent spine defines `INV-n`, so this document defines the invariants the three stories must not break. Every decision in [Invariants and decisions](#invariants-and-decisions) is checked against them.

| Id | Invariant |
|---|---|
| **INV-1 — No content on the server** | No plaintext, private key, session key, or ciphertext fragment appears in a database row, log line, metric label, error body, event, or trace attribute. Only public key material, ciphertext envelopes, and routing metadata exist server-side. |
| **INV-2 — One writer per store** | Each database has exactly one owning service. No service reads another's tables, and no shared database user crosses service boundaries. |
| **INV-3 — One `seq` per message, ever** | `seq` is strictly increasing per conversation; a duplicate send returns the original `seq` and never allocates a second one. |
| **INV-4 — One event per message in effect** | Every accepted message produces exactly one `message.created.v1` after consumer dedupe; no message is silently unpublished. |
| **INV-5 — Every exchange is traceable** | Every response and every event carries the correlation ID of the request that caused it. |
| **INV-6 — Envelopes are per device** | A response never returns another device's envelope, and never returns any envelope to a non-member of the conversation. |

### Budgets

The initiative and epic carry no numeric OKRs, so these are the only bounds in play. They are recorded here so decisions can be checked against something; if an initiative `arch-spine` is later written with OKR bands, these move there and become derived.

| Id | Budget | Applies to |
|---|---|---|
| **B-1 — Send latency** | p95 ≤ 300 ms at 1 msg/s across 20 conversations on the compose stack | `POST /messages` |
| **B-2 — Page size** | ≤ 100 messages and ≤ 3 MiB per history response | `GET /conversations/{id}/messages` |
| **B-3 — Hold time** | ≤ 30 s per long-poll request | `wait` parameter |
| **B-4 — Payload** | Request body ≤ 4 MiB; decoded ciphertext ≤ 16 KiB; stored envelopes ≤ 4 MiB | Send request |
| **B-5 — Publish lag** | p95 ≤ 2 s from commit to broker at 1 msg/s | Outbox relay |

## Codebase grounding

Verified read-only on 2026-12-02 at `49f4a44` (one commit ahead of the handoff's `ba7e4da`; the same tree state for every module below). Nothing in this section is from memory except where marked.

| Area | State found | Consequence for this epic |
|---|---|---|
| Modules | 10 Maven modules: 8 services plus `libs/common`, `libs/contracts`. Root `pom.xml` sets `spring-boot.version 4.2.0` and `spring-cloud.version 2026.0.0`, `java.version 21`. | Anything added must come through the Boot BOM or be pinned explicitly in `dependencyManagement`. |
| Gateway | `services/gateway` depends on `spring-cloud-starter-gateway-server-webflux` and actuator. `application.yml` has only `server.port: 8080` and actuator exposure `health,info`. No routes, no security starter, no JWT filter. | Routes are new config. The Boot 4 / Gateway 5 property prefix is `spring.cloud.gateway.server.webflux.routes`; the Boot 3 prefix `spring.cloud.gateway.routes` silently binds nothing (verified against the Spring Cloud Gateway property appendix and a 2025.1/4.0.2 issue report). |
| Key service | `spring-boot-starter-web`, `-validation`, `-actuator`, `contracts`, `common`. Port 8081. No persistence, no JPA/JDBC, no crypto library. | Adds Postgres driver, Flyway, and Bouncy Castle. |
| Message service | Same dependency set as key service. Port 8084. No persistence, no Kafka client. | Adds Postgres driver, Flyway, `spring-kafka`, and the outbox. |
| `libs/contracts` | POM-only with `jackson-annotations`. | Gains the shared DTOs plus `jackson-databind` (for `JsonNode`) and `jakarta.validation-api` (annotations only; the implementation arrives with each service's validation starter). |
| `libs/common` | POM-only with `spring-boot-starter`. | Gains the correlation-ID filter and log-context helper shared by gateway and services. |
| Data | No Flyway, no `schema.sql`, no entity, no repository. Compose creates `keycloak`, `user_db`, `key_db`, `conversation_db`, `message_db`, `notification_db`, `presence_db` on first init. | Both schemas are greenfield; `message_db` and `key_db` are the only ones touched. Migrations run per service against its own database. |
| Broker | Compose runs Redpanda `v24.3.7`, single node, Kafka API on `localhost:9092`, admin on `9644`, console on `8089`. No topic bootstrap anywhere. | The relay or an admin client must create `message.created.v1` on startup; the smoke check must not assume a pre-existing topic. |
| Tests | No test sources in any module. CI runs `./mvnw -B -ntp -DskipTests package`, then `./mvnw -B -ntp test` on `ubuntu-latest` with Temurin 21. | All four required test areas are greenfield; the CI runner has a container runtime, which makes Testcontainers viable. |
| Bouncy Castle | Not a dependency anywhere. Latest `bcprov-jdk18on` on Maven Central is `1.87` (verified 2026-12-02 via `maven-metadata.xml`). | Story #9 adds and pins it in the root `dependencyManagement`; only the key service uses it. Its `Ed25519` verifier implements the plain-hash verification XEdDSA uses, so no libsignal code is needed (AD-11). |
| Secrets | `.env` is gitignored; compose defaults are dev-only. Repo is public (D-020). | The dev JWT secret lives in `.env`, never in a committed file, and no example token is committed. |
| Compose README | Lists Redis as "Presence/cache/idempotency support". | Stale for idempotency: [ADR-0002 §3.2](../../../../../docs/adr/0002-api-event-and-envelope-conventions.md) puts send idempotency in Postgres only. Fix the line in story #9's PR; it is documentation, not a ticket change. |

**Deliberate deviations from framework defaults**, because two builders would otherwise choose differently:

- Request DTOs reject unknown properties (`FAIL_ON_UNKNOWN_PROPERTIES` enabled), contrary to Boot's default. Response and event parsing keeps the default (ignore unknown).
- `management.endpoint.health.probes.enabled` is set explicitly to `true`; probe endpoints are not exposed by default outside a Kubernetes-detected environment, and this epic never runs in Kubernetes.
- `RestClient` is used for any server-side HTTP call, never `RestTemplate` (D-003). The skeleton has no such call yet; the first one will be a consumer in epic #20.

## Story seam contracts

Every shape below is normative in [ADR-0002](../../../../../docs/adr/0002-api-event-and-envelope-conventions.md); this table is the index that keeps three tickets from inventing variants. `contract.yaml` mirrors the same set in machine-readable form.

| Seam | Owner story | Shape | ADR § |
|---|---|---|---|
| `POST /api/v1/messages` | #9 send/read | Request: `conversationId`, `clientMessageId`, optional `contentType`, `envelopes[]` where each entry is `{recipientDeviceId, ciphertext, keyMetadata}` and `keyMetadata` is required. Response: `messageId`, `conversationId`, `seq`, `clientMessageId`, `contentType`, `createdAt`. `201` create, `200` replay, `409` conflict, `413` over a bound, `400` malformed base64. | §2, §3, §4 |
| `GET /api/v1/conversations/{conversationId}/messages` | #9 send/read | `beforeSeq` \| `afterSeq` \| neither, `limit`, `wait`; ascending page plus `hasMore`, `nextBeforeSeq`, `nextAfterSeq`; caller-device `envelope` only. | §5 |
| `PUT /api/v1/users/{userId}/devices/{deviceId}/keys` | #9 send/read | `registrationId`, `identityKey`, `signatureScheme`, `signedPreKey{keyId, publicKey, signature}`, `oneTimePreKeys[]`. `204`. `403` when `sub != userId`. | §2.8 |
| `GET /api/v1/users/{userId}/keys` | #9 send/read | `userId` plus `devices[]`, each with `deviceId`, `registrationId`, `identityKey`, `signatureScheme`, `signedPreKey`, `oneTimePreKey` (nullable). `200` with an empty `devices[]` when nothing is published — never `404`, because the key service does not read `user-db` (INV-2). | §2.9 |
| Error responses | #9 (all), #10 (relay errors via logs only) | `application/problem+json` with `type`, `title`, `status`, `detail`, `instance`, `code`, `correlationId`, and `errors[]` on `validation-failed` only. | §6 |
| `X-Correlation-ID` | #9 (gateway and both services), #10 (into the event) | Request header, response header, MDC key, event field. | §7 |
| `message.created.v1` | #10 outbox | Envelope fields plus a payload without ciphertext; topic per canonical name; key `conversationId`; dedupe on `eventId`. | §8 |
| `GET /actuator/health/liveness`, `/readiness`, `/health` | #9 | Liveness = process; readiness = `readinessState` (+ `db` for key/message); aggregate includes `broker` on message service. | §9 |

### Shared Java artifacts in `libs/contracts`

| Package | Types | Note |
|---|---|---|
| `io.phoenixseal.contracts.message` | `SendMessageRequest`, `SendMessageResponse`, `Envelope`, `MessageView`, `MessagePage` | `Envelope.keyMetadata` is `com.fasterxml.jackson.databind.JsonNode`, never a typed protocol class. |
| `io.phoenixseal.contracts.key` | `KeyBundlePublishRequest`, `KeyBundleResponse`, `DeviceKeyBundle`, `SignedPreKeyView`, `OneTimePreKeyView` | Public material only; no field for a private key exists. |
| `io.phoenixseal.contracts.problem` | `Problem`, `ProblemField` | Defined here rather than reusing Spring's `ProblemDetail` so the field set cannot drift with the framework version, and so `libs/contracts` stays free of `spring-web`. |
| `io.phoenixseal.contracts.event` | `EventEnvelope<T>`, `MessageCreatedV1` | Producer and consumer share one type; consumers parse with a `TypeReference`. |

`libs/contracts` gains `jackson-databind` and `jakarta.validation:jakarta.validation-api`. Validation annotations live on the DTOs so the two services cannot disagree about a bound; the implementation comes from each service's `spring-boot-starter-validation`.

### Build-order seam: who writes the outbox row

Story #9 lands the send transaction, and story #10 lands publication. The transaction boundary is part of the contract (ADR-0002 §4, GAD §9.1), so **#9 inserts the outbox row inside the send transaction from its first commit, and #10 adds the relay, topic creation, retry behaviour, and the duplicate-suppression proof.** The alternative — #9 writing a message without an outbox row — would make #10 rewrite a tested transaction and would leave INV-4 half-enforced between the two merges. Story #10's first checklist item is therefore satisfied on the day it starts rather than implemented again.

### Scale of the key bundle contract

`PUT` replaces the device's identity key and signed prekey and appends one-time prekeys (`ON CONFLICT DO NOTHING`, so a key id is never reused). `GET` returns at most one unused one-time prekey per device and marks it consumed atomically (`FOR UPDATE SKIP LOCKED`), so the same prekey is never handed to two senders — the one property X3DH requires from the server. When a device's prekeys are exhausted, `oneTimePreKey` is `null` and the client may still start a session.

The server verifies the signed-prekey signature with Bouncy Castle before storing it (D-017). `signatureScheme` is `xeddsa`: the 32-byte `identityKey` is a Curve25519 Montgomery u-coordinate, converted to Edwards form before `Ed25519.verify` runs over the 32 raw bytes of `signedPreKey.publicKey` (AD-11, ADR-0002 §2.8.1). `ed25519` is a declared-but-rejected value in this epic; accepting it would need a client that actually emits it. This proves the bundle is internally consistent — signature, public key, and identity key agree — but not that the device owns the identity key, because no device registry exists yet; epic #12 closes that. `registrationId` is opaque to the server: stored and returned in 1–16383, never interpreted, so a non-libsignal client can populate it. A publish that would leave more than 200 unused one-time prekeys for a device is `400 validation-failed`.

## Data schema and migrations

Two databases, two owners, no shared tables (INV-2). Both schemas are created by Flyway migrations in the owning module's `src/main/resources/db/migration`; the message service owns `message_db`, the key service owns `key_db`. No service is given credentials for another service's database.

```mermaid
erDiagram
  conversation_ref ||--o{ conversation_member_ref : "has"
  conversation_ref ||--|| conversation_sequences : "counts"
  conversation_ref ||--o{ messages : "orders"
  messages ||..|| outbox : "queued as"
```

### `message_db`, migration `V1__message_store.sql`

| Table | Columns | Constraints and indexes |
|---|---|---|
| `conversation_ref` | `conversation_id uuid`, `created_at timestamptz` | PK `conversation_id`. A foreign projection of conversation data, not ownership: in this epic it is seeded by the dev profile; epic #12 replaces the seed with a projection fed by `conversation.*` events. |
| `conversation_member_ref` | `conversation_id uuid`, `user_id uuid` | PK `(conversation_id, user_id)`, FK to `conversation_ref`. Same projection rule; membership here is a stub used only for the `403` path. |
| `conversation_sequences` | `conversation_id uuid`, `last_seq bigint not null default 0` | PK `conversation_id`, FK to `conversation_ref`. The row lock on this row is the per-conversation send serializer. |
| `messages` | `message_id uuid`, `conversation_id uuid`, `seq bigint`, `sender_user_id uuid`, `sender_device_id uuid`, `client_message_id text`, `content_type text`, `envelopes jsonb`, `request_hash char(64)`, `created_at timestamptz` | PK `message_id`; `UNIQUE (conversation_id, seq)`; `UNIQUE (sender_device_id, client_message_id)`; `CHECK (content_type = 'CIPHERTEXT')`; `CHECK (jsonb_array_length(envelopes) BETWEEN 1 AND 100)`; `CHECK (octet_length(envelopes::text) <= 4194304)`; `created_at` defaults to `now()`. |
| `outbox` | `id bigint generated always as identity`, `event_id uuid`, `event_type text`, `version int`, `aggregate_id uuid`, `partition_key text`, `payload jsonb`, `headers jsonb`, `created_at timestamptz`, `published_at timestamptz`, `attempts int`, `next_attempt_at timestamptz`, `last_error text` | PK `id`; `UNIQUE (event_id)`; partial index on `(id) WHERE published_at IS NULL` for the relay scan; `next_attempt_at` defaults to `now()`. |

Deliberate additions to GAD §8.2's message row: `request_hash` (the conflict rule needs it, ADR-0002 §3.3) and the `CHECK` constraints. GAD §8.2 is a draft; the amendment is recorded in [Spine impact and deferred](#spine-impact-and-deferred) rather than made here.

`device_cursors` and any receipt table are **not** created in this epic. They belong to epic #16, and a table with no writer would be dead weight the next epic has to migrate around.

The send transaction, in order:

1. `UPDATE conversation_sequences SET last_seq = last_seq + 1 WHERE conversation_id = :id RETURNING last_seq` — no row means the projection row vanished after the membership check; treat that as `404`, never `500`.
2. `INSERT INTO messages ... RETURNING created_at` — the response and the event both take their timestamp from the committed row, never from the application clock.
3. `INSERT INTO outbox ...` with `event_id`, `event_type = 'message.created'`, `version = 1`, `partition_key = conversationId`, `payload` from the event DTO, `headers` from the correlation ID.
4. `COMMIT`, then respond `201`.

A duplicate key surfaces as a unique-violation on step 2; the handler rolls back, re-reads the existing row by `(sender_device_id, client_message_id)`, compares `request_hash`, and returns `200` or `409`. Because the sequence increment is inside the same transaction, the rollback also returns the number, so INV-3 survives the conflict path.

### `key_db`, migration `V1__key_store.sql`

| Table | Columns | Constraints and indexes |
|---|---|---|
| `device_keys` | `device_id uuid`, `user_id uuid`, `registration_id int`, `identity_key bytea`, `signature_scheme text`, `created_at timestamptz`, `updated_at timestamptz` | PK `device_id`; index on `(user_id)` for bundle fetch; `CHECK (octet_length(identity_key) = 32)`; `CHECK (registration_id BETWEEN 1 AND 16383)`. |
| `signed_prekeys` | `device_id uuid`, `key_id int`, `public_key bytea`, `signature bytea`, `created_at timestamptz` | PK `(device_id, key_id)`, FK to `device_keys`; `CHECK (octet_length(public_key) = 32)`; `CHECK (octet_length(signature) = 64)`. The bundle returns the highest `key_id` per device. |
| `one_time_prekeys` | `device_id uuid`, `key_id int`, `public_key bytea`, `used_at timestamptz` | PK `(device_id, key_id)`, FK to `device_keys`; partial index `(device_id) WHERE used_at IS NULL` for the `SKIP LOCKED` pick; `CHECK (octet_length(public_key) = 32)`. |

There is no private-key column, no encrypted-blob column, and no column whose name suggests either. A 32-byte Curve25519 public key and a 64-byte Ed25519 signature are the only binary shapes the schema accepts, and the length `CHECK`s make an accidental private key insertion fail rather than persist.

The key service never reads `user_db`. A `PUT` is authorized only by `sub == userId` in the token; the device registry that could prove device ownership does not exist yet, so the row records the claim for epic #12 to reconcile. A `GET` for an unknown user returns `200` with `devices: []`, which is indistinguishable from a user with no published keys — deliberate, so the key service is not a user-existence oracle.

A publish request is rejected with `400 validation-failed` when the resulting unused one-time prekey count would exceed 200 per device, or when it carries more than 100 prekeys.

### Migration rules

- Flyway, versioned `V<n>__<description>.sql`, forward-only. No `down` scripts and no `flyway clean` outside test-scoped containers; a mistake is corrected by the next forward migration.
- Additive only in this epic: no column drops, no type narrowing, no constraint that existing rows cannot satisfy.
- Migrations run at service start in dev and compose profiles — with a single instance per service in this epic that is safe. Epic #23 owns the multi-instance `flyway migrate`-before-start pattern.
- The schema is owned by the service that runs the migration, never by a shared module and never by a compose init script. `infra/compose/initdb/001-create-databases.sql` creates empty databases; it must not create tables.
- Every integration test runs the real migrations against a Testcontainers Postgres, so a migration that fails to apply fails CI rather than a laptop.

### Dev seed

`message_db` needs at least one conversation to accept a send. A dev-profile bean (`PHOENIXSEAL_DEV_SEED=true`, off by default) inserts one conversation `00000000-0000-4000-8000-000000000001` with user `…000000000011` owning device `…000000000111` and device `…000000000112`, and user `…000000000021` owning device `…000000000211`. Both users are members; user `…000000000031` is deliberately **not** a member, so the `403` path has a caller to test. Two devices on one user is the multi-device case; the e2e smoke test uses those fixed ids. The seed is a dev-profile bean, never a migration, so no fixture row can reach a deployed database.

## Component and state flows

```mermaid
flowchart LR
  C1[Simulated device A1] -->|REST + dev JWT| GW[Gateway :8080<br/>JWT, correlation ID, routing]
  C2[Simulated device B1] -->|REST + dev JWT| GW
  GW -->|/api/v1/users/*/keys| KS[Key service :8081<br/>public keys, prekey hand-out]
  GW -->|/api/v1/messages<br/>/api/v1/conversations/*/messages| MS[Message service :8084<br/>envelopes, seq, idempotency, outbox row]
  KS --> KDB[(key_db)]
  MS --> MDB[(message_db)]
  MS -->|outbox relay| RP[(Redpanda)]
  RP -->|message.created.v1| SC[Test-scope consumer<br/>dedupe on eventId]
```

Only these three services are built in this epic. User, conversation, notification, presence, and retention stay shells; the gateway does not route to them.

### Send, including the duplicate and conflict paths

```mermaid
sequenceDiagram
  autonumber
  participant D as Device A1
  participant G as Gateway
  participant M as Message service
  participant DB as message_db

  D->>G: POST /api/v1/messages + Bearer
  G->>G: validate JWT (sub, dev, exp)
  alt token invalid
    G-->>D: 401 problem unauthorized
  end
  G->>G: assign or adopt X-Correlation-ID
  G->>M: forward with X-Correlation-ID
  M->>M: validate body, caps, contentType
  alt invalid or too large
    M-->>D: 400 problem validation-failed / 413 payload-too-large
  end
  M->>DB: membership lookup in conversation_member_ref
  alt conversation unknown
    M-->>D: 404 problem not-found
  else not a member
    M-->>D: 403 problem forbidden
  else member
    M->>DB: BEGIN
    M->>DB: UPDATE conversation_sequences RETURNING last_seq
    M->>DB: INSERT messages
    alt unique (sender_device_id, client_message_id) violated
      M->>DB: ROLLBACK
      M->>DB: SELECT existing by key
      alt request_hash equal
        M-->>D: 200 original messageId + seq
      else request_hash differs
        M-->>D: 409 problem idempotency-conflict
      end
    else inserted
      M->>DB: INSERT outbox (message.created, v1)
      M->>DB: COMMIT
      M-->>D: 201 messageId + seq
    end
  end
```

The relay runs after commit, not inside it:

```mermaid
sequenceDiagram
  autonumber
  participant R as Outbox relay
  participant DB as message_db
  participant B as Redpanda

  loop every 500 ms
    R->>DB: SELECT unpublished rows ORDER BY id LIMIT 100 FOR UPDATE SKIP LOCKED
    R->>B: publish message.created.v1 (key = conversationId, acks=all)
    alt broker acknowledged
      R->>DB: UPDATE outbox SET published_at = now() WHERE id IN (...)
      R->>DB: COMMIT
    else publish failed
      R->>DB: ROLLBACK, then UPDATE attempts, next_attempt_at, last_error in a new transaction
      Note over R,B: stop the batch at the failure; never skip ahead
    end
  end
```

A crash between the broker acknowledgement and the `published_at` update leaves the row unpublished, so it is published again with the same `eventId`. That is at-least-once by design (B-5, INV-4); the test-scope consumer's `(consumer, eventId)` primary key makes it exactly-once in effect, which is what story #10's verify measures.

### Message lifecycle

```mermaid
stateDiagram-v2
  [*] --> Accepted: send tx commits (seq allocated, outbox row written)
  Accepted --> Published: relay receives broker ack and marks published_at
  Accepted --> Accepted: relay failure with backoff (attempts incremented)
  Published --> [*]
  Accepted --> Expired: retention deletion (epic #16, not built here)
  Expired --> [*]
```

There is no `Failed` state: a relay failure is a delay, never a drop. A message whose publication never succeeds is a bug that the `broker` health indicator and the publish-lag budget are meant to expose, not a row the system is allowed to discard.

### Failure paths worth naming

| Failure | Behaviour | What a builder must not do |
|---|---|---|
| Broker down | Sends still succeed and return `201`; outbox rows accumulate; `broker` indicator red, readiness still green | Do not fail the send, and do not make broker health a readiness gate |
| Database down | `503 service-unavailable`, readiness red | Do not retry the send in the service |
| Relay crash mid-batch | Rows stay unpublished and are re-published with the same `eventId` | Do not delete or rewrite outbox rows on failure |
| Duplicate concurrent send | Unique index serializes; the loser re-reads and returns `200` or `409` | Do not pre-check with a `SELECT` and call that idempotency |
| Long-poll with no traffic | `200` with an empty page after `wait`, cursor echoed | Do not return `204`, and do not drop the client's cursor |
| Gateway restart | In-flight requests fail; clients retry with the same `clientMessageId` | Do not retry with a new `clientMessageId` |

## AI and probabilistic boundaries

<!-- settled out: the epic introduces no LLM, RAG, agent loop, classifier, or other probabilistic component, so deterministic/probabilistic boundaries, eval gates, and spend caps do not apply. -->

## Invariants and decisions

No parent spine exists, so local decisions start at `AD-1`. Each one names the invariant or budget it serves and the ADR section that carries its normative text.

### AD-1 — The server treats the envelope as opaque bytes

- **Binds:** the send request DTO, the `messages.envelopes` column, the history projection, and every log and error path.
- **Prevents:** one builder adding a typed `keyMetadata` parser or a decrypted preview while another stores the raw JSON — either would break D-015 and the replay hash.
- **Rule:** the request accepts exactly `conversationId`, `clientMessageId`, `contentType`, and `envelopes[]` of `{recipientDeviceId, ciphertext, keyMetadata}`; `keyMetadata` is required and opaque except for `scheme = "signal-v1"`; unknown request fields are rejected; `contentType` is always `CIPHERTEXT`; the server decodes a ciphertext only to check the 16 KiB bound and never stores anything it did not receive in those fields.
- **Why:** INV-1, D-015; ADR-0002 §2.

### AD-2 — `clientMessageId` is the only idempotency key, enforced in Postgres

- **Binds:** `POST /messages`, the `messages` unique index, and the replay/conflict branch.
- **Prevents:** a Redis cache alongside the row (two consistency domains) and an `Idempotency-Key` header that silently disagrees with the body.
- **Rule:** the scope is `(senderDeviceId, clientMessageId)` unique across the store; the row stores a SHA-256 of the canonical body; identical body returns `200` with the original `messageId` and `seq`, a different body returns `409`, and `Idempotency-Key` must equal `clientMessageId` when present.
- **Why:** INV-3 and INV-4; ADR-0002 §3.

### AD-3 — `seq` comes from a row-locked per-conversation counter inside the send transaction

- **Binds:** the send transaction, `conversation_sequences`, and the ordering promise given to consumers.
- **Prevents:** a Postgres sequence (gaps on rollback) or an application-side `max(seq)+1` (two senders reading the same max) producing either holes or duplicates.
- **Rule:** allocate with `UPDATE … RETURNING` on the conversation's counter row in the same transaction that inserts the message; a rollback returns the number; a replay never allocates; consumers may rely on monotonicity but never on contiguity.
- **Why:** INV-3, B-1; ADR-0002 §4.

### AD-4 — Every error is RFC 7807 Problem Details with a stable `code`

- **Binds:** all four endpoints, both services, and the gateway's own filters.
- **Prevents:** one service returning Spring's default error body while another returns a custom envelope, leaving clients with two parsers and leaking framework detail.
- **Rule:** media type `application/problem+json`; fields `type`, `title`, `status`, `detail`, `instance`, `code`, `correlationId`, and `errors[]` only on `validation-failed`; `code` is the client-facing contract and `type` is derived; `detail` strings are authored constants that never include ciphertext, plaintext, key material, tokens, stack traces, or SQL.
- **Why:** INV-1 and INV-5; ADR-0002 §6.

### AD-5 — `X-Correlation-ID` is the single trace key

- **Binds:** the gateway filter, both services' filters, the logging context, and the event envelope.
- **Prevents:** a per-service generated id that makes a two-service bug report untraceable, and a rejected malformed header that fails a send for no user-visible reason.
- **Rule:** 16–64 characters from `A-Z a-z 0-9 . _ -`; the gateway generates a v4 UUID when absent or invalid; first valid value wins; the value is echoed on every response, bound to the SLF4J MDC key `correlationId`, and copied into `message.created.v1`; an invalid header is replaced, never rejected.
- **Why:** INV-5; ADR-0002 §7.

### AD-6 — Events carry identifiers, never ciphertext

- **Binds:** the outbox payload, the relay, the topic, and the future consumers in epics #16, #20, and #23.
- **Prevents:** the broker becoming a second content store with different retention and access control, and two consumers disagreeing about whether the envelope is in the event.
- **Rule:** canonical name `<entity>.<action>.v<version>`; `type = message.created`, `version = 1`, topic `message.created.v1`; partition key `conversationId`; headers `eventId`, `type`, `version`, `correlationId`; payload has no ciphertext or `keyMetadata`; delivery is at-least-once, ordered per conversation, and every consumer dedupes on `(consumer, eventId)` inside its own transaction.
- **Why:** INV-1, INV-4, B-5; ADR-0002 §8.

### AD-7 — History is keyset-paged by `seq` and long-polls on `afterSeq`

- **Binds:** the history endpoint, the client's paging loop, and the future realtime read path.
- **Prevents:** offset paging (shifted by retention deletion), a timeout response that loses the client's cursor, and a device receiving an envelope it cannot decrypt.
- **Rule:** `beforeSeq` or `afterSeq`, never both, neither for the newest page; `limit` 1–100 default 50; `wait` 0–30 s only with `afterSeq`; ascending `messages` with `hasMore`, `nextBeforeSeq`, `nextAfterSeq`; an empty or timed-out page echoes the request's `afterSeq`; `envelope` is the caller device's entry or `null`.
- **Why:** INV-6, B-2, B-3; ADR-0002 §5.

### AD-8 — The skeleton stubs identity and membership behind the shapes epic #12 will satisfy

- **Binds:** the gateway's JWT filter, the two services' principal extraction, and the dev seed.
- **Prevents:** a Keycloak dependency creeping into this epic, and a later swap that changes the claims, the `403` shape, or the membership semantics of a tested endpoint.
- **Rule:** the gateway accepts only HS256 tokens signed with `PHOENIXSEAL_DEV_JWT_SECRET` and requires claims `sub`, `dev`, `exp`, `iss = phoenixseal-dev`; the filter is active only in the `dev` profile and fails closed when the secret is absent; services read sender identity from `sub` and `dev` and nothing else; membership comes from `conversation_member_ref`, seeded only by the dev profile; epic #12 replaces the filter with `spring-boot-starter-oauth2-resource-server` and the seed with a projection, without touching a request or response shape.
- **Why:** the epic boundary assigns real identity to #12; ADR-0002 §1 fixes the claim names.
- **Expires:** with epic #12.

### AD-9 — Each service owns its schema through forward-only Flyway migrations

- **Binds:** `message_db`, `key_db`, the compose init scripts, and every integration test.
- **Prevents:** a shared schema module, a compose init script that creates tables, or a `schema.sql` that diverges from the migrations.
- **Rule:** migrations live in the owning module, are versioned and additive, have no down scripts, and are exercised by every integration test against a Testcontainers Postgres; `infra/compose/initdb` creates empty databases only; the message row gains `request_hash` and the `CHECK` constraints beyond GAD §8.2.
- **Why:** INV-2; ADR-0001's DB-per-service rule; ADR-0002 §2.7.

### AD-10 — Verification is two layers: Testcontainers tests, plus one compose smoke run

- **Binds:** `./mvnw test`, story #9's and #10's acceptance tests, and the epic's "two simulated devices" proof.
- **Prevents:** tests that silently skip when no container runtime is present (a green build proving nothing), and an end-to-end claim that only exists as a manual screenshot.
- **Rule:** unit and integration tests use Testcontainers Postgres (and Redpanda for the outbox test) and are required, not skippable; `./mvnw test` without a container runtime fails loudly; a JUnit test tagged `e2e` runs against the compose stack with `-Dgroups=e2e` and `-DbaseUrl=http://localhost:8080`, excluded from the default Surefire run, and asserts the full two-device journey plus exactly one broker event; the compose README documents `DOCKER_HOST` for Podman users.
- **Why:** the epic's `Done when` names both `./mvnw test` and the compose journey; CI runs on `ubuntu-latest`, which has a container runtime.

### AD-11 — Signed prekeys are XEdDSA, verified with Bouncy Castle after point conversion

- **Binds:** `PUT /api/v1/users/{userId}/devices/{deviceId}/keys`, the Key Service verification adapter, and the `signatureScheme` enum in ADR-0002 §2.8.
- **Prevents:** a client emitting Signal's default scheme while the server rejects it or stores it unverified, and a second scheme added later as a new required request field.
- **Rule:** `signatureScheme = "xeddsa"` is the accepted value. The server clears bit 255 of the 32-byte `identityKey`, rejects `u >= p` and the identity/small-order points, converts to the Edwards y-coordinate with `y = (u − 1) / (u + 1) mod p`, and verifies the 64-byte signature over the 32 raw bytes of `signedPreKey.publicKey` with Bouncy Castle's `Ed25519.verify`. XEdDSA verification uses the plain Ed25519 hash; `hash1`/`0xFE` is signing-only, so no XEdDSA implementation is added. `ed25519` is declared but rejected with `400 validation-failed` until a native-Edwards client exists. `registrationId` is opaque: stored and returned in 1–16383, never interpreted.
- **Why:** D-017 forbids libsignal on the server; OQ-1; ADR-0002 §2.8, §2.8.1.
- **Verified by:** known-answer vectors from libsignal's `curve25519_test` (valid, flipped message, flipped signature, non-canonical `u`) in story #9. A verifier that cannot be shown to reject each case is not accepted.

## Stack

Versions read from the repository, or verified externally on 2026-12-02. Entries marked *BOM* are managed by `spring-boot-dependencies` 4.2.0: the resolved version is whatever the BOM pins, and story #9 must read it from `./mvnw dependency:tree` rather than copy a version from elsewhere into the POM.

| Name | Version | Source |
|---|---|---|
| Java (Temurin) | 21 | `pom.xml`, CI workflow |
| Spring Boot | 4.2.0 | `pom.xml` |
| Spring Cloud | 2026.0.0 | `pom.xml`; brings Spring Cloud Gateway's `server-webflux` starter |
| Maven Wrapper | present in repo | `mvnw`, `mvnw.cmd` |
| Bouncy Castle (`bcprov-jdk18on`) | 1.87 | Maven Central metadata, verified 2026-12-02; new pin in root `dependencyManagement` |
| PostgreSQL | 16 (`postgres:16-alpine`) | `infra/compose/docker-compose.yml` |
| Redpanda | v24.3.7 | `infra/compose/docker-compose.yml` |
| Redis | 7 (`redis:7-alpine`) | Compose only; not used by this epic |
| `org.postgresql:postgresql` | *BOM* | New runtime dependency, message and key services |
| `org.flywaydb:flyway-core` + `flyway-database-postgresql` | *BOM* | New; the Postgres module is required by Flyway 10+ and is the easiest omission to make |
| `org.springframework.kafka:spring-kafka` | *BOM* | New; message service only |
| `com.fasterxml.jackson.core:jackson-databind` | *BOM* | New in `libs/contracts` |
| `jakarta.validation:jakarta.validation-api` | *BOM* | New in `libs/contracts`, annotations only |
| Testcontainers (`postgresql`, `kafka`) | *BOM* | New, test scope |
| JUnit 5, AssertJ, Mockito | *BOM* via `spring-boot-starter-test` | Already present in every module |

Not added in this epic: Spring Security (the dev filter is a hand-written WebFilter using `javax.crypto.Mac`, replaced in #12), Redis client, OpenTelemetry, Jib. Bouncy Castle is used for signature verification only — it is not a client crypto library and does not replace libsignal (D-016, Q-009).

## Spine impact and deferred

**No parent `arch-spine` exists,** so there is no Contract index to register into yet. When an initiative-level spine is written, it must register the rows for `POST /messages`, the history endpoint, the two key endpoints, the Problem shape, and `message.created.v1`, and it must import `INV-1`–`INV-6` and `B-1`–`B-5` from here rather than renumber them. `B-1`–`B-5` are provisional until the compose smoke run measures them (OQ-2). Owner: Tarek, trigger: the first initiative-level `arch-spine`.

Amendments this design implies for existing draft documents (not made here; GAD v0.2 is owned by Tarek):

| Document | Change | Reason |
|---|---|---|
| GAD §8.2 | Add `request_hash` to the message row and note the `CHECK` constraints | ADR-0002 §3.3 requires the fingerprint |
| GAD §10 | State that `clientMessageId` is the send idempotency key and `Idempotency-Key` is for endpoints without a business key | The current wording names both without a precedence rule |
| `infra/compose/README.md` | Remove "idempotency support" from the Redis line | Send idempotency is Postgres-only (ADR-0002 §3.2) |
| ADR-0002 | `signatureScheme` now accepts `xeddsa` and rejects `ed25519`; `registrationId` is opaque; §2.8.1 records why Bouncy Castle verifies XEdDSA. It remains `Proposed` and awaits Tarek's acceptance | OQ-1 and OQ-3 resolved 2026-12-03; story #6 closes against it |

Deferred, each with the level that owns it:

| Deferred item | Owner | Trigger |
|---|---|---|
| Rate limiting at the gateway, including the `429` `Retry-After` behaviour already fixed in ADR-0002 §6 | epic #23 (production hardening) | Before any public deployment |
| SSE / WebSocket delivery | epic #20 | After receipts and presence |
| Receipts, per-device cursors, presence | epic #16 | Next epic |
| Retention deletion, and its interaction with idempotency keys that vanish with the row | epic #16 | Next epic |
| Device registry and device ownership validation for key publishes and envelope recipients | epic #12 | Next epic |
| Keycloak JWT validation and real membership projection (replacing AD-8's stubs) | epic #12 | Next epic |
| Generated OpenAPI document and a schema registry for events | epic #23 | When a second consumer exists |
| Topic partition count, retention, and cleanup policy tuning | epic #23 | At deployment |
| Multi-instance migration ordering and relay leader election | epic #23 | Before more than one replica per service |
| `traceparent`/OpenTelemetry replacing `X-Correlation-ID` | epic #23 | When tracing lands |

Per-story implementation detail deliberately left to `bmad-build`: class and package layout, the exact SQL of the relay, the retry backoff curve, test fixtures, and the dev token-minting script's location.

## Open questions

All four are settled as of 2026-12-03. `OQ-1` and `OQ-3` changed ADR-0002 §2.8 before acceptance; the ADR remains `Proposed` until Tarek accepts it, which is story #6's only remaining gate. Nothing here re-opens a settled GAD or ADR-0001 decision.

| Id | Question | Resolution | Owner and landing point |
|---|---|---|---|
| OQ-1 | Which signature scheme does a client emit for `signedPreKey.signature`? | **Settled: XEdDSA, verified server-side.** XEdDSA verification uses the plain Ed25519 hash, so Bouncy Castle's `Ed25519.verify` is sufficient after converting the Montgomery `identityKey` to Edwards form and rejecting identity/small-order points. The earlier assumption that Bouncy Castle "implements Ed25519 but not XEdDSA" was wrong about verification and is replaced by AD-11. `signatureScheme` now accepts `xeddsa` and rejects `ed25519` as declared-but-unimplemented. Fallback (store the signature unverified) is rejected: a verifier that silently passes is worse than no verifier. | Implemented in story #9; Tarek confirms at ADR acceptance; ADR-0002 §2.8.1, AD-11. |
| OQ-2 | The initiative has no numeric OKR document; are `B-1`–`B-5` the right bounds? | **Settled: adopt them as provisional budgets.** The numbers are consistent with one local Postgres transaction and a 500 ms relay poll at demo scale. Measure p50/p95 during the compose smoke run at the stated load (1 msg/s, 20 conversations) and record the observed values in the epic file. They do not become CI pass/fail gates; the only test assertion is a loose `p95 < 2 s` ceiling in the `e2e` group to catch pathological regressions. If an initiative spine later defines real OKRs, these move there and become derived. | Tarek, at the compose smoke run; no code change in #9 or #10. |
| OQ-3 | Should the first client platform (Q-005) be fixed before the wire contract is frozen? | **Settled: no.** The envelope, sequence, error, and event shapes are platform-neutral. The one leak was `registrationId`, a Signal concept; it is now declared opaque to the server (stored and returned, never interpreted, 1–16383), so a non-libsignal client can populate it with any in-range value. The real platform coupling is long-poll behaviour under mobile background execution, which belongs to epic #20's SSE decision. Q-005 stays open without contract risk. | Tarek; ADR-0002 §2.8; epic #20 for long-poll-to-SSE. |
| OQ-4 | Does the skeleton need a production consumer of `message.created.v1`, or is a test-scope consumer sufficient for story #10? | **Settled: test-scope consumer, using the production dedupe path.** #10 must put the dedupe insert in real code (not inline in the test), force the failure mode by publishing the same outbox row twice or failing the `published_at` update after the broker ack, and assert one consumer effect against two broker records with the same `eventId`. The test reads with `assign()` + `seekToBeginning` (or a unique group with `auto.offset.reset=earliest`), never `subscribe()` alone. No production consumer is built here; that stays with epic #20. | Sofia rewords #10's verify line when refining; no architecture change. |

Recorded 2026-12-03. The changes to ADR-0002 are `signatureScheme = xeddsa` (with §2.8.1), the opaque `registrationId` rule, and the matching `contract.yaml` values; the rest of the ADR is unchanged.
