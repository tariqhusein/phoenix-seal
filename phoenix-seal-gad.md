# PhoenixSeal — General Architecture Document (GAD)

| Field | Value |
|---|---|
| **Project** | PhoenixSeal |
| **Document** | General Architecture Document (GAD) |
| **Version** | 0.2 (Draft) |
| **Date** | 2026-12-02 |
| **Owner** | Tarek Husein (`Tarek.husein88@gmail.com`) |
| **Repository** | [`tariqhusein/phoenix-seal`](https://github.com/tariqhusein/phoenix-seal) — public; `main` is PR-only |
| **Backlog** | GitHub Issues under the `PhoenixSeal MVP` milestone; [Project #2](https://github.com/users/tariqhusein/projects/2) |
| **Maven groupId** | `io.phoenixseal` |
| **Related docs** | `java-microservices-setup.md`, `messaging-backend-architecture.md` (repo root) |

Changes in v0.2 (2026-12-02): reconciled the document with the repository at `c45a503`, corrected the `libs/contracts` module name and the in-repo document paths, recorded the public and PR-only repository decisions, marked the libsignal decision provisional until AGPL is accepted, and replaced the phase-per-epic backlog with one initiative and five capability epics.

---

## 1. Executive Summary

PhoenixSeal is a **backend-only, REST-first instant messaging platform** inspired by WhatsApp-style messaging. It is designed as a Java microservices system for two goals: a **learning/portfolio project** and a **small production MVP**.

The core differentiators are:
- **Client-side end-to-end encryption (E2E)** — the server stores ciphertext envelopes and public key material only; private keys never leave client devices.
- **Multi-device from day one** — device registration, per-device key bundles, per-device sync cursors, and per-device delivery/read receipts.
- **Pragmatic microservices** — clear service boundaries, database-per-service, event-driven integration, and a small initial footprint suitable for a free/low-cost deployment.

---

## 2. Goals, Scope, and Non-Goals

### 2.1 Goals
- Provide secure 1:1 and group messaging APIs.
- Support multiple devices per user from the first release.
- Keep message content confidential from the backend through client-side E2E.
- Demonstrate production-minded microservice patterns: API gateway, auth, DB-per-service, outbox, idempotency, observability, CI/CD, Kubernetes.
- Stay operable on free/low-cost infrastructure.

### 2.2 In Scope (MVP / Phased)
- User profiles, contacts, blocks.
- Device registration and device management.
- Public key bundle publishing/fetching (public material only).
- 1:1 and group conversations, max **20 participants** per group.
- Per-conversation **configurable retention**.
- Send encrypted messages as **one ciphertext envelope per recipient device**.
- Message history with keyset pagination by conversation sequence (`seq`).
- Per-device delivery/read receipts; user-level status derived from device statuses.
- Presence (online/last seen), derived from device presence.
- REST APIs and long-polling for near-real-time delivery.
- Retention worker and deletion events.

### 2.3 Later / Out of Scope (Initial)
- WebSocket/SSE realtime gateway (Phase 4).
- Media upload/download with client-side encrypted blobs (Phase 4).
- End-to-end encrypted backup/recovery.
- Full-text message search (content search is incompatible with E2E; metadata-only search may come later).
- Rich message types, reactions, edits, typing indicators.
- Native/mobile/web UI clients (backend exposes APIs only).

### 2.4 Non-Goals
- WhatsApp-scale global infrastructure on day one.
- Inventing custom cryptography.
- Distributed transactions across services.

---

## 3. Key Decisions

| ID | Decision | Status | Rationale / Notes |
|---|---|---|---|
| D-001 | Project name **PhoenixSeal** | Confirmed | Repo `tariqhusein/phoenix-seal`, groupId `io.phoenixseal`. |
| D-002 | Java 21 (Temurin) | Confirmed | Already installed; LTS; supported by current Spring Boot. |
| D-003 | Spring Boot 4.2.x + Spring Cloud 2026.0.x | Confirmed | Current supported line; use `RestClient`, not deprecated `RestTemplate`. |
| D-004 | Maven + Maven Wrapper, monorepo | Confirmed | Simple for solo/small team; reproducible builds in CI. |
| D-005 | GitHub + GitHub Actions + GHCR | Confirmed | Source, CI/CD, container registry in one ecosystem. |
| D-006 | GitHub Projects for planning | Confirmed | Free, native to issues/PRs. Backlog lives on [Project #2](https://github.com/users/tariqhusein/projects/2) under the `PhoenixSeal MVP` milestone; Jira/YouTrack/Linear considered. |
| D-007 | Podman Desktop / Podman CLI | Confirmed | Docker-compatible, open-source Docker Desktop replacement. |
| D-008 | Jib for container image builds | Confirmed (planned) | Builds OCI images without a Docker daemon. No Jib plugin is configured at v0.2; images are not built in CI yet. |
| D-009 | Local Kubernetes: kind (Podman) or k3s in WSL2 | Pending | Decide after WSL2 reboot/verification. |
| D-010 | Cloud: Oracle Cloud Always Free ARM + k3s | Confirmed | No permanent free managed K8s; OCI Always Free provides 2 OCPU/12 GB ARM VM. |
| D-011 | PostgreSQL per service; Neon preferred | Pending final pick | Neon/Supabase free tiers suitable for dev/MVP; evaluate pause/sleep behavior. |
| D-012 | Group size limit = 20 | Confirmed | Keeps fanout simple (ciphertext envelope per recipient device). |
| D-013 | Retention configurable per conversation | Confirmed | Policy in Conversation Service; enforced by Message Service + Retention Worker. |
| D-014 | Multi-device from day one | Confirmed | Devices are first-class; per-device cursors/receipts/presence. |
| D-015 | Client-side E2E is core | Confirmed | Server never sees plaintext or private keys. |
| D-016 | Crypto: `org.signal:libsignal-client` for clients | Provisional | Signal Protocol (X3DH + Double Ratchet), pinned and wrapped behind an interface. AGPL-3.0 acceptance is unresolved (Q-009); no client distribution before it is. |
| D-017 | Server-side crypto verification: Bouncy Castle | Confirmed | Pure Java, ARM-safe; do not use libsignal native libs on k3s VM. |
| D-018 | Read receipt: user-level READ when any device reads | Confirmed | Per-device statuses still tracked; user status = max device status. |
| D-019 | Presence: user online if any device online | Confirmed | Derived from device presence in Redis. |
| D-020 | Repository is public | Confirmed 2026-12-02 | Enables free SonarCloud and open CI; no secrets in git, `.env` files ignored. |
| D-021 | `main` is PR-only | Confirmed 2026-12-02 | Branch protection requires a pull request and the CI check; agents and humans never push to `main` directly. |
| D-022 | One initiative with capability epics | Confirmed 2026-12-02 | The six GAD phases are delivered as five capability epics under `PhoenixSeal MVP`; `phase:*` labels remain rollout markers, not epics. |
| D-023 | Planning artifacts in `_bmad-output/`, agent rules in `AGENTS.md` | Confirmed 2026-12-02 | Requirements and story contracts live beside the code; `.agents/` is gitignored and restored from `skills-lock.json`. |

---

## 4. Constraints and Assumptions

- **Backend only**: no UI in initial scope; REST APIs are the contract.
- **Free-tier constraints**: OCI Always Free ARM is limited (2 OCPU / 12 GB RAM / 200 GB storage / 10 TB egress). Keep MVP lightweight.
- **E2E metadata leakage**: server can see participants, timestamps, envelope counts/sizes, device IDs, and routing metadata. Content is encrypted.
- **Signal library caveats**: `libsignal-client` is AGPL-3.0; acceptance is still open (Q-009), so no client is distributed until an ADR records the decision. Native bindings are not suitable for Linux ARM64 server deployment.
- **Eventual consistency**: acceptable for receipts, presence, push, retention deletion, and search indexes; not acceptable for message sequence assignment.
- **WSL2/Podman**: local runtime verification pending reboot on the development machine.

---

## 5. Architecture Principles

1. **Security first**: private keys and plaintext stay on clients.
2. **Own your data**: each service owns its database; no cross-service DB reads.
3. **Async by event, sync by API**: use REST for commands/queries; events for fanout and integration.
4. **Idempotent by default**: retries are safe; consumers deduplicate.
5. **Strong where required, eventual where acceptable**: strong local transactions for message+outbox; eventual for derived views.
6. **Design seams, not premature scale**: start simple (REST + long-poll, small fanout), add realtime/media/search later.
7. **Operational simplicity**: prefer free, observable, self-hostable components suited to a small ARM cluster.

---

## 6. System Context

```mermaid
flowchart LR
  subgraph Clients[Client Applications - future]
    A1[Mobile App]
    A2[Desktop App]
    A3[Web App]
  end

  A1 -->|HTTPS REST / Long-poll| GW[PhoenixSeal API Gateway]
  A2 -->|HTTPS REST / Long-poll| GW
  A3 -->|HTTPS REST / Long-poll| GW

  GW --> AUTH[Keycloak]
  GW --> CORE[PhoenixSeal Microservices]

  CORE --> PG[(PostgreSQL per service)]
  CORE --> REDIS[(Redis)]
  CORE --> BUS[(Kafka / Redpanda)]
  CORE --> OBJ[(Object Storage\nMinIO / R2)]

  BUS --> PUSH[Push Provider - later]
  CORE --> OBS[Observability\nPrometheus/Grafana/Loki]
```

---

## 7. Container / Service Architecture

```mermaid
flowchart LR
  Client -->|REST + JWT| GW[API Gateway\nSpring Cloud Gateway]

  GW --> KC[Keycloak]
  GW --> US[User Service]
  GW --> KS[Key Service]
  GW --> CS[Conversation Service]
  GW --> MS[Message Service]

  US --> UDB[(user-db)]
  KS --> KDB[(key-db\npublic keys only)]
  CS --> CDB[(conversation-db)]
  MS --> MDB[(message-db\nciphertext + outbox)]

  MS -->|outbox publish| BUS[(Kafka / Redpanda)]
  CS -->|events| BUS
  US -->|device events| BUS

  BUS --> NS[Notification Service]
  BUS --> PS[Presence Service]
  BUS --> RW[Retention Worker]

  NS --> NDB[(notification-db)]
  PS --> R[(Redis)]

  RW -->|delete expired| MDB
  RW -->|message.deleted.v1| BUS
```

### 7.1 Service Catalog

| Service | Responsibility | Owns | MVP |
|---|---|---|---|
| **API Gateway** | Single REST entry point, JWT validation, rate limiting, correlation IDs, routing | None (stateless) | Yes |
| **Keycloak** | Identity provider, login, JWT issuance/refresh | Keycloak DB | Yes |
| **User Service** | Profiles, contacts, blocks, device registry, push tokens | `user-db` | Yes |
| **Key Service** | Public identity keys, signed prekeys, one-time prekeys; no private keys | `key-db` | Yes |
| **Conversation Service** | Conversations, participants (max 20), retention policy | `conversation-db` | Yes |
| **Message Service** | Ciphertext envelopes, per-conversation `seq`, history, idempotency, outbox, device cursors | `message-db` | Yes |
| **Notification Service** | Per-device receipts, derived user status, push handoff preparation | `notification-db` | Yes |
| **Presence Service** | Device presence in Redis; derived user presence | Redis | Yes |
| **Retention Worker** | Deletes expired messages by policy; emits deletion events | none (uses Message/Conversation data via events/API) | Yes |
| **Realtime Gateway** | WebSocket/SSE push to connected devices | Redis/pubsub state | Phase 4 |
| **Media Service** | Presigned upload URLs for client-encrypted blobs, metadata | `media-db` + object storage | Phase 4 |
| **Search Service** | Metadata-only indexing/search | search index | Phase 5 |

### 7.2 Implementation status (verified 2026-12-02 at `c45a503`)

The repository is a Phase 0 scaffold, not a running system:

- 10 Maven modules. `libs/common` and `libs/contracts` are POM-only; each of the 8 services contains one `@SpringBootApplication` and one `application.yml`.
- Ports: gateway 8080, key 8081, user 8082, conversation 8083, message 8084, notification 8085, presence 8086, retention 8087. Actuator exposes `health,info`.
- No controllers, repositories, DTOs, configuration properties, or tests exist; `./mvnw test` runs zero tests.
- CI runs Temurin 21, `./mvnw -B -ntp -DskipTests package`, then `./mvnw -B -ntp test`; there is no lint, format, coverage, or image build.
- Local stack: Postgres 16, Redis 7, Redpanda, Redpanda Console, Keycloak 26.2, MinIO (`infra/compose`). `infra/k8s/` is empty.
- No Jib, Spotless, Checkstyle, or Enforcer configuration.

---

## 8. Data Architecture

### 8.1 Data Ownership

| Store | Owner | Key Data | Notes |
|---|---|---|---|
| `user-db` (Postgres) | User Service | users, contacts, blocks, devices | Device includes platform, push token, status, last seen |
| `key-db` (Postgres) | Key Service | identity public keys, signed prekeys, one-time prekeys | **Public material only** |
| `conversation-db` (Postgres) | Conversation Service | conversations, participants, retention_policies | Group max 20 enforced here |
| `message-db` (Postgres) | Message Service | messages, conversation_sequences, outbox, device_cursors | `messages` store ciphertext envelopes, not plaintext |
| `notification-db` (Postgres) | Notification Service | device_receipts, user_receipts | User receipt is derived max of device receipts |
| Redis | Presence / cache | device presence, user presence, short-lived caches | Ephemeral; TTL-based |
| Object storage | Media Service (later) | encrypted media blobs | MinIO local, Cloudflare R2 cloud |

### 8.2 Message Data Model (conceptual)

```text
messages
- message_id (UUID, PK)
- conversation_id (UUID, indexed)
- seq (bigint, unique per conversation)
- sender_user_id
- sender_device_id
- client_message_id (unique with sender_device_id)
- envelopes (JSONB: [{recipientDeviceId, ciphertext, keyMetadata...}])
- created_at
- content_type = "CIPHERTEXT" (generic)

device_cursors
- device_id
- conversation_id
- last_seq
- updated_at
```

### 8.3 Consistency Rules

| Area | Consistency | Mechanism |
|---|---|---|
| Send + sequence + outbox | Strong (local) | Single DB transaction in Message Service |
| Idempotent send | Strong (local) | Unique `(sender_device_id, client_message_id)` |
| Membership / retention reads | Strong-ish | API read + short cache + invalidation events |
| Delivery/read receipts | Eventual | Kafka events, idempotent consumers |
| Presence | Eventual / ephemeral | Redis TTL heartbeats |
| Retention deletion | Eventual | Background worker + `message.deleted.v1` |

---

## 9. Key Flows

### 9.1 Send Encrypted Message

```mermaid
sequenceDiagram
  autonumber
  participant C as Sender Client
  participant G as API Gateway
  participant K as Key Service
  participant M as Message Service
  participant DB as message-db
  participant O as Outbox Relay
  participant B as Kafka
  participant N as Notification Service

  C->>K: GET /keys/bundle/{userId} (recipient devices)
  K-->>C: Public key bundles
  C->>C: Encrypt per recipient device (Signal/X3DH+DR)
  C->>G: POST /messages (envelopes, clientMessageId)
  G->>M: Forward authenticated request
  M->>DB: Tx: check idempotency + assign seq + insert message + outbox
  DB-->>M: Committed
  M-->>C: 201 {messageId, seq}
  O->>DB: Read unpublished outbox
  O->>B: Publish message.created.v1
  B->>N: Consume event
  N->>N: Create device receipts (PENDING)
```

### 9.2 Multi-Device Read Receipt

1. Recipient device fetches/decrypts its envelope.
2. Device calls `POST /messages/{id}/receipts` with `DELIVERED` or `READ`.
3. Notification Service upserts `device_receipts`.
4. Notification Service computes user-level status as `max(device statuses)` where `READ > DELIVERED > PENDING`.
5. `message.status.v1` emitted for sender/realtime consumers.

### 9.3 Retention

1. Conversation Service stores retention mode per conversation.
2. `conversation.retention.updated.v1` emitted on change.
3. Retention Worker finds expired messages and deletes ciphertext rows/media refs.
4. Worker emits `message.deleted.v1`; clients purge local decrypted copies.

---

## 10. API Design Guidelines

- **Base path**: `/api/v1`.
- **Auth**: JWT bearer token, validated at gateway; Keycloak as issuer.
- **Idempotency**: `Idempotency-Key` / `clientMessageId` for sends; unique per sender device.
- **Pagination**: keyset pagination by `seq`, never offset.
- **Long-poll**: `GET /conversations/{id}/messages?afterSeq=X&wait=30s`.
- **Errors**: RFC 7807 Problem Details style (recommended).
- **Versioning**: URI versioning for breaking changes; additive changes preferred.
- **No plaintext**: message endpoints accept/return ciphertext envelopes only.

Initial endpoint groups: `/auth`, `/devices`, `/keys`, `/users`, `/conversations`, `/messages`, `/presence`, `/sync/cursors`.

---

## 11. Security Architecture

### 11.1 End-to-End Encryption
- **Protocol**: Signal Protocol model (X3DH + Double Ratchet).
- **Client library**: `org.signal:libsignal-client` (Java client use). Pin version; wrap behind internal interface.
- **Repository**: Signal Maven repo `https://build-artifacts.signal.org/libraries/maven/`.
- **License**: AGPL-3.0 — acceptance is still open (Q-009); record the decision in an ADR before distributing any client.
- **Server-side**: Bouncy Castle for public-key signature verification only; no libsignal native libs on ARM k3s.

### 11.2 Key Rules
- Private keys never leave client devices.
- Key Service stores only public key material.
- Device removal emits `device.removed.v1`; clients rotate/re-establish sessions.
- Push notifications contain no plaintext/content.

### 11.3 Application Security
- TLS everywhere externally; internal mTLS/service mesh optional later.
- Rate limiting on auth, key fetch, send, and polling endpoints.
- Block list enforced before storing/sending.
- Audit fields: `createdAt`, `senderId`, `senderDeviceId`, `clientMessageId`.
- Secrets in GitHub Actions Secrets / Kubernetes Secrets / Bitwarden; never in git.
- Dependency scanning (Dependabot), image scanning (Trivy), SAST/quality (SonarCloud for public repo).

---

## 12. Deployment & DevOps

### 12.1 Local Development
- **Java 21**, IntelliJ, Git, Maven wrapper.
- **Podman Desktop + Podman CLI** for container runtime.
- **kind** (Podman provider) or **k3s in WSL2** for local Kubernetes.
- Local infra: Postgres, Redis, Redpanda, Keycloak, MinIO via containers.

### 12.2 Cloud MVP
- **Oracle Cloud Always Free ARM** VM: 2 OCPU, 12 GB RAM, 200 GB storage.
- **k3s** single-node cluster initially.
- **Neon** for Postgres (or Supabase alternative).
- **Upstash Redis** if external cache is needed; otherwise Redis in-cluster with care.
- **Cloudflare R2** for future encrypted media.
- **GHCR** for images, **GitHub Actions** for CI/CD, **Argo CD** or `kubectl apply` for deploy.

### 12.3 CI/CD Pipeline

At v0.2 only the build and test step exists; image build, scanning, and deploy are planned.

```mermaid
flowchart LR
  PR[Pull Request] --> CI[GitHub Actions: build/test]
  CI --> SCAN[Trivy + SonarCloud/Dependabot checks]
  SCAN --> MERGE[Merge to main]
  MERGE --> IMG[Jib build image]
  IMG --> GHCR[Push ghcr.io/tariqhusein/phoenix-seal-*:<sha>]
  GHCR --> DEPLOY[kubectl apply / Argo CD sync]
  DEPLOY --> K3S[k3s cluster]
```

### 12.4 Repository Layout

```text
phoenix-seal/
  pom.xml
  mvnw, mvnw.cmd
  AGENTS.md
  libs/
    common/
    contracts/
  services/
    gateway/
    user-service/
    key-service/
    conversation-service/
    message-service/
    notification-service/
    presence-service/
    retention-worker/
  infra/
    compose/
    k8s/            # empty at v0.2
  docs/
    adr/
  _bmad-output/     # requirements and story contracts
  .agents/          # installed skills, gitignored; restore from skills-lock.json
```

### 12.5 Backlog and Delivery Mapping

The backlog is one initiative — `PhoenixSeal MVP` — with five capability epics. The `phase:*` labels remain rollout markers on the issues.

| GAD phase | Epic (GitHub issue) | Outcome |
|---|---|---|
| Phase 0 + Phase 1 | Encrypted walking skeleton (`#7`) | ciphertext send/read, outbox, conventions |
| Phase 2 | Identity and conversations (`#12`) | Keycloak, users/devices, conversations, retention |
| Phase 3 | Delivery, presence, retention (`#16`) | receipts, presence, deletion |
| Phase 4 | Realtime and media (`#20`) | sockets, encrypted blobs |
| Phase 5 | Production hardening (`#23`) | observability, deploy, security and AGPL |

Tracking: GitHub Issues under the `PhoenixSeal MVP` milestone, on Project #2 (Status, Priority, Size, Phase). The requirements and story contracts live in `_bmad-output/initiative-phoenix-seal-mvp/`.

---

## 13. Observability & Resilience

- **Health**: Spring Actuator `/actuator/health`, `/actuator/info`, `/actuator/metrics`.
- **Metrics**: Micrometer + Prometheus + Grafana.
- **Logs**: structured JSON logs; Loki or simple file/cluster logs initially.
- **Tracing**: OpenTelemetry/Jaeger when multi-service flows stabilize.
- **Resilience**: Resilience4j timeouts, retries, circuit breakers; no retries without idempotency.
- **Correlation**: propagate `X-Correlation-ID` from gateway through services and events.

---

## 14. Risks and Mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| AGPL license of `libsignal-client` incompatible with distribution goals | Legal/product | Confirm licensing early; isolate behind interface; evaluate alternatives only if necessary. |
| libsignal native libs unavailable on ARM64 server | Deployment failure | Keep libsignal in clients only; use Bouncy Castle on server. |
| OCI Always Free limits too small for full stack | Performance/instability | Keep MVP lean; defer Search/Realtime/Media; use managed free DB/Redis where helpful. |
| Free-tier DB pause/sleep (Neon/Supabase) | Cold starts, poor demo UX | Choose provider based on behavior; keep-alive only where policy allows; document limitation. |
| E2E complexity delays MVP | Schedule/learning overhead | Phase 1 walking skeleton includes E2E; start with narrow client prototype and clear crypto boundary. |
| Eventual consistency confuses clients | UX bugs | Clear status model, per-device cursors, idempotent APIs, explicit receipt semantics. |
| Secrets/config leakage | Security incident | Bitwarden, GitHub Secrets, `.gitignore`, scanning, no secrets in logs. |

---

## 15. Open Questions

| ID | Question | Recommended Direction |
|---|---|---|
| Q-001 | Exact retention modes and who can change them? | Propose `KEEP_FOREVER, 24H, 7D, 30D, 90D`; 1:1 any participant, group admins only. |
| Q-002 | Should presence show per-device details to others? | No — expose only derived user presence. |
| Q-003 | Max encrypted message/envelope size? | Define small text limit first (e.g. 8-16 KB payload); media via Media Service. |
| Q-004 | Offline client outbox behavior? | Confirm: clients queue locally and resend with same `clientMessageId`; server already supports. |
| Q-005 | Target client platforms for first E2E prototype? | Pick one first (desktop or Android) to validate libsignal integration; does not block the backend. |
| Q-007 | Local k8s: kind+Podman or k3s in WSL2? | Decide after WSL2 reboot verification. |
| Q-008 | PostgreSQL provider: Neon or Supabase? | Neon preferred for per-service DBs/branching; confirm final pick. |
| Q-009 | AGPL-3.0 acceptance for `libsignal-client`, and what distribution is allowed? | Decide before any client distribution; keep the server libsignal-free (Bouncy Castle only). Owner: security review story. |

---

## 16. References

- Repository: https://github.com/tariqhusein/phoenix-seal
- Backlog: https://github.com/users/tariqhusein/projects/2 (Project #2, `PhoenixSeal MVP` milestone)
- Internal: `messaging-backend-architecture.md` (repo root)
- Internal: `java-microservices-setup.md` (repo root)
- Internal: `docs/adr/` (accepted decisions)
- Spring Boot: https://spring.io/projects/spring-boot
- Spring Cloud: https://spring.io/projects/spring-cloud
- Signal Protocol: https://signal.org/docs/
- libsignal: https://github.com/signalapp/libsignal
- Oracle Cloud Always Free: https://www.oracle.com/cloud/free/
- GitHub pricing/plans: https://github.com/pricing
- Podman Desktop: https://podman-desktop.io/