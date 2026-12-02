# PhoenixSeal — Messaging Backend Architecture Design v0.3

Status: draft for discussion
Last updated: 2026-12-01

Related: `java-microservices-setup.md` (online services checklist), `phoenix-seal-gad.md` (GAD)

**Project:** PhoenixSeal  
**Repo:** `tariqhusein/phoenix-seal`  
**Maven groupId:** `io.phoenixseal`

Changes in v0.2: group limit 20, configurable retention per conversation, multi-device from day one, client-side end-to-end encryption.
Changes in v0.3: selected `org.signal:libsignal-client` for clients, Bouncy Castle for server-side verification, and any-device-read receipt semantics.

---

## 1. Goal and constraints

Build the **backend only** for an instant-messaging application similar to WhatsApp, exposed through **REST APIs** first. A UI for multiple platforms can be added later.

Dual goal:
- **Learning / portfolio:** show clean service boundaries, event-driven design, CI/CD, Kubernetes, and real security thinking.
- **Small production MVP:** low operational overhead, reliable encrypted message storage and delivery.

**Confirmed constraints**
- Maximum **20 participants per group** → simple fanout; no need for specialized fanout trees or sharded delivery.
- **Retention is configurable per conversation** → policy lives in Conversation Service, enforced by Message Service + a retention worker.
- **Multi-device from day one** → devices are first-class entities; per-device cursors, receipts, and presence.
- **End-to-end encryption is a core requirement and happens at the client** → the server never sees plaintext or private keys.

**Assumptions**
- Real-time delivery is needed eventually, but v0.1 uses REST + long-polling. A WebSocket/SSE gateway is a later seam.
- We use a mature crypto library/protocol rather than inventing cryptography. Signal Protocol / X3DH + Double Ratchet is the reference model.
- The server can still see metadata: participants, timestamps, message size, and device IDs. We minimize leakage where practical.

---

## 2. Functional scope for v0.1

**In scope**
- User profiles, contacts, blocking
- 1:1 and group conversations (max 20 members)
- Per-conversation retention policy
- Device registration and management (multi-device)
- Public key bundles / one-time prekeys (public material only)
- Send encrypted messages: one ciphertext envelope per recipient device
- Message history with keyset pagination by `seq`
- Per-device and aggregated per-user delivery/read receipts
- Presence derived from device presence
- Idempotent sends scoped to sender device
- Long-polling for new messages
- Retention worker with deletion events

**Later**
- WebSocket/SSE realtime gateway
- Media attachments (client-encrypted before upload)
- Metadata-only search (content search is impossible with E2E)
- Reactions, edits/deletes, typing indicators
- Client-side encrypted backups / recovery key

---

## 3. Service map

```mermaid
flowchart LR
  Client -->|REST / long-poll| GW[API Gateway]
  GW --> KC[(Keycloak)]
  GW --> US[User Service]
  GW --> KS[Key Service]
  GW --> CS[Conversation Service]
  GW --> MS[Message Service]

  US --> UDB[(user-db)]
  KS --> KDB[(key-db: public bundles only)]
  CS --> CDB[(conversation-db + retention policy)]
  MS --> MDB[(message-db: ciphertext + outbox + device cursors)]

  MS -->|publish| BUS[(Kafka / Redpanda)]
  CS -->|publish| BUS
  US -->|publish| BUS
  BUS --> NS[Notification Service]
  BUS --> PS[Presence Service]
  BUS --> RW[Retention Worker]
  BUS --> RT[Realtime Gateway - later]

  NS --> NDB[(notification-db: per-device receipts)]
  PS --> REDIS[(Redis: device presence)]
```

### 3.1 Services

| Service | Responsibility | MVP? |
|---|---|---|
| **API Gateway** | REST entry, JWT validation, rate limiting, correlation IDs, routing. Spring Cloud Gateway. | Yes |
| **Keycloak** | Authentication, JWT issuance, refresh tokens. Self-hosted free. | Yes |
| **User Service** | Profiles, contacts, blocks, device registry (deviceId, platform, push token, lastSeen). Owns `user-db`. | Yes |
| **Key Service** | Stores **public** identity keys, signed prekeys, and one-time prekeys. Never stores private keys. Owns `key-db`. | Yes |
| **Conversation Service** | Conversation metadata, participants (max 20), per-conversation retention policy. Owns `conversation-db`. | Yes |
| **Message Service** | Stores ciphertext envelopes, allocates per-conversation `seq`, history, idempotency, device cursors, outbox. Owns `message-db`. | Yes |
| **Notification Service** | Consumes message events, tracks per-device receipts, derives user-level status, prepares push requests. Owns `notification-db`. | Yes |
| **Presence Service** | Device-level presence in Redis; derives user-level presence (online if any device online). | Yes |
| **Retention Worker** | Deletes expired ciphertext by conversation policy, emits `message.deleted.v1` so clients purge local copies. | Yes |
| **Realtime Gateway** | WebSocket/SSE; subscribes to events and pushes to connected devices. | Phase 2 |
| **Media Service** | Presigned URLs for client-encrypted blobs; attachment metadata. | Phase 2 |
| **Search Service** | Metadata-only search (participant/date). Content search is impossible with E2E. | Phase 3, optional |

**Why not more services?** Contacts, blocks, and devices stay together in User Service. Keys could live in User Service, but separating Key Service makes the "public material only" boundary explicit and auditable.

---

## 4. Data ownership

| Service | Store | Main records |
|---|---|---|
| User Service | PostgreSQL `user-db` | `users`, `contacts`, `blocks`, `devices (deviceId, userId, platform, pushToken, lastSeen, status)` |
| Key Service | PostgreSQL `key-db` | `identity_keys (userId, deviceId, publicKey)`, `signed_prekeys`, `one_time_prekeys` |
| Conversation Service | PostgreSQL `conversation-db` | `conversations`, `participants`, `retention_policies (conversationId, mode, setBy, updatedAt)` |
| Message Service | PostgreSQL `message-db` | `messages (conversationId, seq, senderId, senderDeviceId, ciphertext envelopes JSONB, createdAt)`, `conversation_sequences`, `outbox`, `device_cursors (deviceId, conversationId, lastSeq)` |
| Notification Service | PostgreSQL `notification-db` | `device_receipts (messageId, deviceId, status)`, `user_receipts (messageId, recipientUserId, status)` |
| Presence Service | Redis | `device_presence:{deviceId}`, `user_presence:{userId}` (derived) |
| Media Service | Object storage + `media-db` | `attachments (mediaId, conversationId, uploaderId, size, ciphertextRef)` |

Rules:
- No service reads another service's database.
- Private keys **never** leave the client device. Key Service stores only public key material.
- Message rows contain ciphertext envelopes, not readable content. `type` is generic (`CIPHERTEXT`) to avoid leaking message kind.

---

## 5. Events and topics

Versioned JSON topics; contracts live in the repo.

| Topic | Producer | Consumers | Core payload |
|---|---|---|---|
| `conversation.created.v1` | Conversation Service | Notification, Presence | `conversationId`, `participantIds`, `type`, `retentionPolicy` |
| `conversation.retention.updated.v1` | Conversation Service | Message Service, Retention Worker | `conversationId`, `mode`, `updatedAt` |
| `device.registered.v1` | User Service | Key Service, Notification, Presence | `userId`, `deviceId`, `platform` |
| `device.removed.v1` | User Service | Key Service, Message Service, Notification, Realtime | `userId`, `deviceId` |
| `key.bundle.updated.v1` | Key Service | Realtime (future) | `userId`, `deviceId` |
| `message.created.v1` | Message Service | Notification, Presence, Retention, Realtime | `messageId`, `conversationId`, `senderId`, `seq`, `envelopes[]`, `createdAt` |
| `message.status.v1` | Notification Service | Message Service, Realtime | `messageId`, `deviceId`, `recipientUserId`, `status`, `timestamp` |
| `message.deleted.v1` | Retention Worker | All clients via Realtime, Notification | `messageId`, `conversationId`, `reason: RETENTION` |
| `user.presence.v1` | Presence Service | Notification, Realtime | `userId`, `status`, `lastSeen` |

**Outbox pattern:** Message Service writes the message + outbox row in one transaction. A relay publishes and marks published. No lost events.

**At-least-once delivery:** consumers deduplicate by `eventId` or by `(messageId, deviceId)`.

---

## 6. REST API surface (v0.1)

Base path: `/api/v1`. All endpoints except registration/login require `Authorization: Bearer <jwt>`.

### Auth / devices
- `POST /auth/register`, `POST /auth/login` — Keycloak (or proxied through Gateway).
- `POST /devices` — register device: `{platform, pushToken, publicKeyBundle?}`
- `GET /devices` — list current user's devices.
- `DELETE /devices/{deviceId}` — remove device (triggers `device.removed.v1`, key rotation).

### Keys (Key Service)
- `POST /keys/bundle` — publish `{identityPublicKey, signedPrekey, signature, oneTimePrekeys[]}`.
- `GET /keys/bundle/{userId}` — fetch bundles for all devices of a user (used before first message).
- `POST /keys/prekeys` — replenish one-time prekeys.
- `GET /keys/bundle/{userId}/devices/{deviceId}` — single device bundle.

### Users
- `POST /users`, `GET /users/{id}`, `PUT /users/me`
- `POST /users/me/contacts`, `GET /users/me/contacts`
- `POST /users/me/blocks/{userId}`
- `GET /users/{id}/presence`

### Conversations
- `POST /conversations` — `{type: DIRECT|GROUP, participantIds[], name?}` (max 20 for GROUP).
- `GET /conversations` — list for current user.
- `GET /conversations/{id}`
- `POST /conversations/{id}/participants`
- `DELETE /conversations/{id}/participants/{userId}`
- `PUT /conversations/{id}/retention` — `{mode: KEEP_FOREVER|H_24|D_7|D_30|D_90}`

### Messages
- `POST /messages`
  ```json
  {
    "clientMessageId": "uuid-from-sender-device",
    "conversationId": "...",
    "envelopes": [
      { "recipientDeviceId": "...", "ciphertext": "base64...", "ephemeralKey": "..." }
    ]
  }
  ```
  Header: `Idempotency-Key: <clientMessageId>`
  Response `201`: `{messageId, conversationId, seq, createdAt}`

- `GET /conversations/{id}/messages?limit=50&beforeSeq=1234`
- `GET /conversations/{id}/messages?afterSeq=1234&wait=30s` — long-poll.
- `GET /messages/{id}` — envelope list + status summary.
- `POST /messages/{id}/receipts` — `{status: DELIVERED|READ}` reported by a recipient device.

### Presence
- `PUT /presence` — heartbeat for current device.
- `GET /users/{id}/presence` — derived from any online device.

### Sync (multi-device)
- `GET /sync/cursors?conversationId=...` — current device's `lastSeq`.
- `PUT /sync/cursors` — update `lastSeq` for current device/conversation.

---

## 7. Core flows

### 7.1 Send an encrypted message

1. Sender client loads its own session state, fetches recipient key bundles from Key Service (cached).
2. Client derives per-device session keys (X3DH / Double Ratchet) and encrypts the plaintext separately for **each recipient device**.
3. Client sends `POST /messages` with an envelope per device. Group of 20 × 2 devices ≈ 40 envelopes — acceptable.
4. Message Service:
   - Checks idempotency by `(senderDeviceId, clientMessageId)`.
   - Validates membership via Conversation Service (cached) and that conversation size ≤ 20.
   - Allocates next `seq` for the conversation.
   - Inserts message + outbox in one transaction.
   - Returns `201` with `messageId` and `seq`.
5. Outbox relay publishes `message.created.v1`.
6. Notification Service creates a `device_receipt` per envelope recipient. It derives the user-level status as the **max** of device statuses (`READ > DELIVERED > PENDING`).
7. Presence Service decides online vs push. Push payloads contain **no message content**, only a generic "New message".
8. Each recipient device long-polls (or later receives WebSocket push), decrypts its envelope, marks delivered, then read.

### 7.2 Multi-device sync

- Every device has its own `device_cursors` row per conversation.
- A device requests history with `afterSeq = its own lastSeq`.
- Sending from device A produces a message that device B discovers via its cursor and decrypts using its own session state.
- Idempotency is scoped to `senderDeviceId`, so two devices cannot collide on `clientMessageId`.

### 7.3 Retention deletion

1. Conversation Service stores retention mode; changes emit `conversation.retention.updated.v1`.
2. Message Service caches the policy per conversation.
3. Retention Worker periodically selects messages where `createdAt < now - retentionPeriod`.
4. It hard-deletes ciphertext rows and emits `message.deleted.v1`.
5. Clients receiving that event purge their local decrypted copies. Media blobs are deleted by Media Service on the same event.
6. Deletion is eventual — acceptable for chat.

### 7.4 Device removal / key rotation

1. `DELETE /devices/{deviceId}` emits `device.removed.v1`.
2. Key Service deletes that device's public bundles.
3. Other devices are told via realtime/long-poll event to rotate sessions and re-key affected group conversations.
4. The removed device's push token is invalidated.

---

## 8. Ordering, idempotency, delivery

- **Ordering is per conversation** via monotonic `seq`. Clients sort by `seq` and use it as their sync cursor.
- **Idempotency** is `(senderDeviceId, clientMessageId)` unique — safe for retries and cross-device clients.
- **Delivery is per device**, aggregated per user:
  - `device_receipts`: one row per `(messageId, recipientDeviceId)`.
  - `user_receipts`: one row per `(messageId, recipientUserId)` with derived max status.
- **Events are at-least-once**; consumers deduplicate.
- **No distributed transactions.** The only strong transaction is message + outbox inside Message Service.

---

## 9. Consistency model

| Operation | Consistency | Why |
|---|---|---|
| Message send + sequence assignment | **Strong**, inside Message Service | Never lose a message or duplicate a sequence. |
| Key bundle publish/fetch | Strong read-after-write for publishing; cache fetch | Sessions must start from correct public keys. |
| Conversation membership / retention policy | Strong-ish, cache with short TTL + events | Prevents sending to removed users and wrong retention. |
| Device receipts / read status | **Eventually consistent** | Seconds of lag is normal in chat. |
| Presence | **Eventually consistent / ephemeral** | Redis TTL, no durability required. |
| Retention deletion | **Eventually consistent** | Background worker + deletion events. |
| Search index (metadata-only) | **Eventually consistent** | Index lag expected. |

**Rule:** "my message was sent" is strongly consistent locally. Everyone else's view of it is eventually consistent.

---

## 10. Deployment topology

**Local**
- kind (Podman provider) or k3s in WSL2
- Postgres containers or Neon dev branches
- Redis: local or Upstash free
- Kafka: Redpanda community container
- Keycloak: container
- Object storage: MinIO locally

**Cloud MVP**
- Oracle Cloud Always Free ARM VM (2 OCPU / 12 GB) running k3s
- Neon free Postgres per service
- Upstash free Redis
- Cloudflare R2 for encrypted media blobs
- GHCR + GitHub Actions + Argo CD
- Cloudflare DNS/TLS

With 12 GB RAM, skip OpenSearch initially — E2E makes content search impossible anyway.

---

## 11. Security and privacy

- **Client-side E2E:** private keys never leave the device. Server stores ciphertext envelopes only.
- **Protocol:** Signal Protocol (X3DH + Double Ratchet). **Recommended library: `org.signal:libsignal-client`** (current releases ~0.102.x, Rust core with JNI, Java API). Use the official Signal Maven repository `https://build-artifacts.signal.org/libraries/maven/`; older versions exist on Maven Central but stop at 0.86.x. Pin the version and wrap it behind our own interface because Signal states APIs may change and external use is unsupported. License is **AGPL-3.0** — check that this is acceptable before distributing. The old `org.whispersystems:signal-protocol-java` is legacy/unmaintained; avoid it. Do not hand-roll crypto.
- **Server-side crypto:** Key Service only needs to verify signed prekey signatures. Use **Bouncy Castle** (pure Java, works on ARM) for that; do **not** depend on libsignal native libraries on the ARM VM. `libsignal-client` bundles Windows x64/Linux x64/macOS natives but not Linux ARM64, so keep it in clients, not k3s.
- **Alternatives considered:** Bouncy Castle and Google Tink are primitive libraries, not full Signal protocols (Tink's GitHub is also archived/read-only). `LivotovLabs/kodium` (Kotlin Multiplatform, X3DH + Double Ratchet, Apache-2.0) is promising for shared client code across future platforms, but it is very new (created 2026, ~27 commits, a fixed ML-KEM bug in v1.1.0) — not recommended as the production crypto engine yet.
- **Group encryption:** sender encrypts per recipient device. With max 20 members this is practical.
- **Public key bundles** are verifiable via safety numbers / QR out of band (client feature).
- **Metadata leakage:** server sees participants, timestamps, envelope count/size, and device IDs. Keep `type` generic and pad payload sizes where feasible.
- **Push notifications** must never include plaintext or sender content — use a generic "New message" notification.
- **Backups/recovery:** out of scope for v0.1. Seam: client-side encrypted backup blob with a user-held recovery key; server stores opaque bytes.
- **Device removal** triggers key rotation events; group sessions must be re-established.
- JWT validation at gateway; rate limiting on send, key-fetch, and auth endpoints.
- Block list enforced before message insertion.
- Retention deletion must also remove media blobs and emit deletion events to clients.

---

## 12. Phased delivery plan

**Phase 0 — Foundations**
GitHub repo, Maven modules, CI, GHCR, local Kubernetes.

**Phase 1 — Encrypted walking skeleton**
Key Service + device registration + Message Service. Send ciphertext, allocate `seq`, idempotency, history, long-poll. **E2E is in Phase 1, not bolted on later.**

**Phase 2 — Identity and conversations**
Keycloak, User Service, Conversation Service, 1:1/groups, retention policy.

**Phase 3 — Delivery, presence, retention**
Kafka + outbox, Notification Service (device receipts), Presence Service, Retention Worker.

**Phase 4 — Realtime and media**
WebSocket/SSE gateway, Media Service with client-side encryption + R2.

**Phase 5 — Polish**
Metadata-only search, observability, backup/recovery seam, hardening.

---

## 13. Decisions made

| Decision | Choice | Notes |
|---|---|---|
| Crypto approach | Signal Protocol via `org.signal:libsignal-client` | Official, maintained Signal implementation. Use in clients; wrap behind our own interface. AGPL-3.0 licensing must be accepted before distribution. |
| Server-side key verification | Bouncy Castle | Pure Java / ARM-safe; do not load libsignal natives on k3s. |
| Legacy `signal-protocol-java` | Rejected | Unmaintained; avoid. |
| Read receipt semantics | User-level READ when **any** device reads | Matches WhatsApp-style behaviour. Per-device statuses are still tracked. |
| Presence semantics | User online if **any** device is online | Already reflected in the design. |

---

## 14. Open questions for next discussion

1. **Retention modes** — confirm exact options and who can change them (any participant for 1:1, admins only for groups?).
2. **Presence visibility** — hide per-device details from other users? Recommended: yes.
3. **Message size limit** — affects envelope count and storage.
4. **Offline client outbox** — confirmed? Server must accept old `clientMessageId`s (already designed for this).
5. **Signal library packaging** — confirm the target client platforms early (Windows/Android/iOS/web) because native bindings differ.
6. **AGPL-3.0 acceptability** — confirm before distributing a client using `libsignal-client`.

---

## 15. What this means for the online-services checklist

| Need | Service from checklist |
|---|---|
| Source, CI, images | GitHub + Actions + GHCR |
| Code quality | SonarCloud (public repo) |
| Kubernetes host | Oracle Cloud Always Free + k3s |
| Per-service databases | Neon (preferred) |
| Device presence / cursors cache | Upstash Redis |
| Encrypted media storage | Cloudflare R2 |
| Secrets | Bitwarden (installed) |
| Auth | Self-hosted Keycloak in k3s |
| Events | Redpanda community in k3s |
