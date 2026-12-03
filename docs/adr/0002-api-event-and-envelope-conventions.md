# ADR-0002: API, Event, and Ciphertext Envelope Conventions

- Status: Accepted
- Date: 2026-12-02
- Accepted: 2026-12-03
- Deciders: Tarek Husein

## Context

PhoenixSeal is a backend-only, REST-first messaging platform with client-side end-to-end encryption ([ADR-0001](0001-initial-architecture.md), D-015). At `49f4a44` the repository is a Phase 0 scaffold: eight services exist as `@SpringBootApplication` shells on ports 8080–8087, `libs/contracts` and `libs/common` are POM-only, and no controller, DTO, migration, or test has been written. Five more services will be filled in across four later epics, by different tickets, without further architecture review.

Epic #7 (`epic-encrypted-walking-skeleton`) proves the riskiest path first: publish public key material, send a ciphertext envelope, read it back in order, publish one broker event. Its gate story #6 requires one accepted ADR from which a reviewer can derive request and event shapes alone, before stories #9 (send/read) and #10 (outbox) are coded. Without it, the envelope, error, idempotency, and event shapes would be invented three times and diverge.

This ADR fixes the wire contract only. It does not decide the cryptographic protocol or its licensing (D-016, Q-009), the client platform (Q-005), receipts, presence, retention, media, or group fanout. It inherits: E2E content and public material only (D-015, GAD §11.2), Bouncy Castle on the server and no libsignal (D-017), multi-device from day one (D-014), base path `/api/v1` and keyset pagination by `seq` (GAD §10), and one local transaction for idempotency + `seq` + insert + outbox (GAD §8.3, §9.1).

Vocabulary used below: a **device** is one client install with its own key material and its own copy of a conversation; an **envelope** is one ciphertext addressed to one recipient device; the **body** is what a client posts; the **event** is what the broker carries. Server-side storage is defined in §2.7.

## Decision

### 1. Wire conventions

| Concern | Rule |
|---|---|
| Base path | `/api/v1`. URI versioning only for breaking changes; additive changes stay in `v1`. |
| JSON naming | `camelCase` on the wire, `snake_case` in SQL, lowercase dotted event names. |
| Media types | `application/json` for requests and success responses; `application/problem+json` for every error (§6); `application/json` for event values. |
| Identifiers | UUID as RFC 9562 canonical string. `messageId` and `eventId` are server-generated v4 UUIDs. `clientMessageId` is a client-chosen opaque string (§3). |
| Timestamps | ISO-8601 UTC, millisecond precision, always suffixed `Z`: `2026-12-02T10:15:30.123Z`. |
| Binary payloads | Standard Base64 (RFC 4648 §4) **with** padding. The server stores the exact string it received and never re-encodes it. |
| Sender identity | Never taken from the body. `sub` is the authenticated user id, `dev` the authenticated device id; both are required claims on every request, and a request without them is `401` (§6). |
| Unknown request fields | Rejected with `400 validation-failed`. Clients must not send fields this ADR does not define. |
| Unknown response and event fields | Ignored, so additive changes are safe for old clients. |

The asymmetry in the last two rows is deliberate: a request carrying an invented field is a client bug worth failing loudly, while an added response field must not break a deployed client.

### 2. Message content and key material

This section fixes every request and response shape this epic puts on the wire: the send request, what is stored for it, and the public-key bundle a client publishes and fetches.

#### 2.1 Request

`POST /api/v1/messages`

Headers: `Authorization: Bearer <jwt>` (required), `Content-Type: application/json`, `X-Correlation-ID` (optional, §7).

```json
{
  "conversationId": "0f9c2a5e-7b41-4f0d-9c2a-5e7b41f0d9c2",
  "clientMessageId": "8f14e45f-ceea-467f-a1b2-0d3c4b5a6e7f",
  "contentType": "CIPHERTEXT",
  "envelopes": [
    {
      "recipientDeviceId": "5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b",
      "ciphertext": "AwgAEn8Q3rT0bq9k...Base64WithPadding...",
      "keyMetadata": {
        "scheme": "signal-v1",
        "messageType": "PREKEY",
        "preKeyId": 1041,
        "signedPreKeyId": 7
      }
    }
  ]
}
```

| Field | Type | Required | Rule |
|---|---|---|---|
| `conversationId` | UUID string | yes | Must exist in the Message Service's local `conversation_ref` projection, otherwise `404 not-found`; the caller must appear in `conversation_member_ref`, otherwise `403 forbidden`. Both tables are the Message Service's own (`message_db`), are seeded by the dev profile in this epic, and are filled from `conversation.*` events in epic #12 (ADR-0001: no cross-service reads). |
| `clientMessageId` | string | yes | 1–128 chars from `A-Z a-z 0-9 . _ : -`; the idempotency key (§3). A UUID is recommended but not required. |
| `contentType` | enum string | no | Defaults to `CIPHERTEXT`. Any other value is `400 validation-failed`. |
| `envelopes` | array | yes | 1–100 entries. Duplicate `recipientDeviceId` within one request is `400 validation-failed`. |
| `envelopes[].recipientDeviceId` | UUID string | yes | The single device this ciphertext is addressed to. |
| `envelopes[].ciphertext` | Base64 string | yes | Decoded size 1–16,384 bytes. Malformed Base64 is `400 validation-failed`; a decoded size outside the bound is `413 payload-too-large` (§6). The server decodes only to check the bound, then stores the string verbatim. |
| `envelopes[].keyMetadata` | object | yes | Opaque to the server except for the required member `scheme` (§2.5). Required, not optional: an absent object and `{}` would otherwise canonicalize differently and turn a retry of the same intent into a `409`. |

#### 2.2 Response

`201 Created` on first acceptance; `200 OK` on an idempotent replay of the same body (§3). The body is identical in both cases:

```json
{
  "messageId": "a3f1c9d2-6b84-4e0a-9d71-2c5f8a4b1e63",
  "conversationId": "0f9c2a5e-7b41-4f0d-9c2a-5e7b41f0d9c2",
  "seq": 42,
  "clientMessageId": "8f14e45f-ceea-467f-a1b2-0d3c4b5a6e7f",
  "contentType": "CIPHERTEXT",
  "createdAt": "2026-12-02T10:15:30.123Z"
}
```

No `Location` header: the body locates the message (`conversationId` + `seq`), and a second locator would drift.

#### 2.3 One envelope per recipient device, including the sender's other devices

A message carries exactly one envelope per recipient **device**, not per user (D-014). The device that authored the message does not send an envelope to itself: it already holds its own outbound state. Every other device belonging to the sender — and every device of every other participant — receives one envelope. The server cannot tell the difference between a recipient device and the sender's other device, and does not need to.

Consequence, stated so it is not discovered at build time: when a device reads its own message back through history (§5), the caller's `envelope` is `null`.

#### 2.4 What the sender must not send

This contract carries no field for plaintext, for a private key, for a decrypted copy, or for a per-user envelope. A client that sends plaintext has nowhere to put it; the request binder rejects unknown fields, so an attempted `text` or `plaintext` field fails with `400 validation-failed` rather than being silently dropped.

#### 2.5 `keyMetadata` is opaque

`keyMetadata` is a JSON object, serialized size at most 1 KiB, that the Message Service stores verbatim and never interprets, with one exception: the required member `scheme` must equal `"signal-v1"`. Its other members (`messageType`, `preKeyId`, `signedPreKeyId`, ratchet identifiers, and anything a future client needs) are the client's private business. The server does not validate them, does not act on them, and must never derive routing or authorization from them.

This is narrower than it looks: the server already knows the recipient devices from the envelope list, so it has no use for protocol metadata. Keeping it opaque means a client-side protocol revision does not require a server change.

#### 2.6 Size and count bounds

| Bound | Value | Enforced by |
|---|---|---|
| Decoded `ciphertext` per envelope | ≤ 16,384 bytes (16 KiB) | Message Service, before the transaction |
| Envelopes per message | 1–100 | Message Service; database `CHECK` |
| Serialized `keyMetadata` per envelope | ≤ 1,024 bytes | Message Service |
| Serialized `envelopes` value stored | ≤ 4 MiB (4,194,304 bytes) | Message Service; database `CHECK` |
| Whole request body | ≤ 4 MiB (4,194,304 bytes) | Message Service (`Content-Length`, then a parse guard) |
| `clientMessageId` | 1–128 chars | Message Service; database column |

16 KiB is the upper end of GAD Q-003's 8–16 KiB range for text, leaving room for a Signal message header. 100 envelopes covers D-012's 20 participants at five devices each, and 100 × (16 KiB decoded ≈ 21.9 KiB as Base64 + 1 KiB `keyMetadata` + JSON overhead) is about 2.3 MiB, so the request and stored bounds are 4 MiB with headroom. The gateway does not enforce body size; the Message Service is the single owner of that rule, so a direct call and a routed call behave identically.

#### 2.7 What the server may and may not store

| May store | May never store |
|---|---|
| `messageId`, `conversationId`, `seq`, `senderUserId`, `senderDeviceId`, `clientMessageId`, `createdAt`, `contentType = CIPHERTEXT` | Plaintext, decrypted content, or a preview of it |
| The `envelopes` JSON array exactly as received: `recipientDeviceId`, `ciphertext`, `keyMetadata` | Any private key, session key, or prekey private half |
| A SHA-256 of the canonical request body, for conflict detection (§3.3) | Any value derived beyond `request_hash`, envelope count, and stored byte size |
| Envelope count and stored byte size, as derived metadata | Per-envelope derived content, decrypted previews, or plaintext hashes |

Any field not listed in the left column may not be stored, and no column may hold it. The same prohibition applies to logs, error `detail` strings, metrics labels, and events. A ciphertext fragment is not "metadata" for logging purposes: only lengths and counts may be logged.

#### 2.8 Key bundle publication

`PUT /api/v1/users/{userId}/devices/{deviceId}/keys`

Authorization: the token's `sub` must equal the `userId` in the path; otherwise `403 forbidden`. Device ownership cannot be proven until the device registry exists (epic #12), so the row records the claim for that epic to reconcile rather than pretending to verify it here.

```json
{
  "registrationId": 1234,
  "identityKey": "Q2xpZW50IGlkZW50aXR5IGtleSwgMzIgYnl0ZXM=",
  "signatureScheme": "xeddsa",
  "signedPreKey": {
    "keyId": 7,
    "publicKey": "U2lnbmVkIHByZWtleSwgMzIgYnl0ZXM=",
    "signature": "RWQyNTUxOSBzaWduYXR1cmUsIDY0IGJ5dGVz..."
  },
  "oneTimePreKeys": [
    { "keyId": 1041, "publicKey": "T25lLXRpbWUgcHJla2V5LCAzMiBieXRlcw==" }
  ]
}
```

`204 No Content` on success. The request is idempotent by content: re-publishing the same bundle is a no-op, and re-publishing with a higher `signedPreKey.keyId` replaces the current signed prekey. The `(userId, deviceId)` row is created on first publish if it does not exist; the device registry that epic #12 introduces later reconciles the claim.

| Field | Type | Required | Rule |
|---|---|---|---|
| `registrationId` | integer | yes | 1–16383, inclusive. Opaque to the server: stored and returned, never interpreted, so a client that is not libsignal may choose any value in range. |
| `identityKey` | Base64 string | yes | Decodes to exactly 32 bytes. Under `xeddsa` these bytes are a Curve25519 Montgomery u-coordinate; the server converts them before verification (§2.8.1). |
| `signatureScheme` | enum string | yes | Accepted value in this epic: `xeddsa` — a Signal XEdDSA signature over `signedPreKey.publicKey`. `ed25519` is declared for a future native-Edwards client but is rejected with `400 validation-failed` here; accepting it without a client that emits it would be an untested path. Any other value is `400 validation-failed`. |
| `signedPreKey` | object | yes | Current signed prekey for the device. |
| `signedPreKey.keyId` | integer | yes | Non-negative; the highest published id becomes current. |
| `signedPreKey.publicKey` | Base64 string | yes | Decodes to exactly 32 bytes. |
| `signedPreKey.signature` | Base64 string | yes | Decodes to exactly 64 bytes. |
| `oneTimePreKeys` | array | no | 0–100 entries. Omitted or empty means "no new prekeys". |
| `oneTimePreKeys[].keyId` | integer | yes | Non-negative; an id already stored for the device is ignored, never overwritten. |
| `oneTimePreKeys[].publicKey` | Base64 string | yes | Decodes to exactly 32 bytes. |

| Rule | Detail |
|---|---|
| Public material only | There is no field for a private key, secret, or seed, and unknown request fields are rejected, so an attempted `privateKey` fails with `400` rather than being dropped. |
| Verification | The server converts the 32-byte Montgomery `identityKey` to an Edwards point, then verifies the 64-byte `signedPreKey.signature` over the 32 raw bytes of `signedPreKey.publicKey` with Bouncy Castle's Ed25519 verifier (D-017), before storing (§2.8.1). An invalid signature is `400 validation-failed`, never `403` — it is a malformed bundle, not a permission problem. This proves the bundle is internally consistent, **not** that the device owns the identity key: with no device registry, a self-signed bundle from an arbitrary key pair is accepted, and epic #12 closes that gap. |
| One-time prekeys | Appended by `keyId`; an existing `keyId` is never overwritten (so a consumed prekey cannot be revived). At most 100 per request, and a publish is rejected with `400 validation-failed` when it would leave more than 200 unused for the device. |
| Device row | Upserted by `(userId, deviceId)`. Republishing with a different `userId` for the same `deviceId` is `403 forbidden`, so a device id cannot be silently re-owned. |
| Size | The whole body obeys the 4 MiB bound (§2.6). |

##### 2.8.1 Why Bouncy Castle can verify an XEdDSA signature

XEdDSA verification uses the plain Ed25519 equation with `h = SHA-512(R || A || M)`. The `hash1` / `0xFE` variant is used only when signing, not when verifying, so Bouncy Castle's stock Ed25519 verifier is sufficient once `A` is in Edwards form.

The server's adapter, inside story #9, is:

1. Clear bit 255 of the 32-byte `identityKey` and reject `u >= p`.
2. Reject the identity and small-order Montgomery points (`u` in `{0, 1, p−1}`); XEdDSA itself only checks `on_curve`, and these points carry no usable key.
3. Compute `y = (u − 1) / (u + 1) mod p`, encode `y` little-endian with the high bit clear, and reject `y >= p`.
4. Verify the 64-byte signature over the 32 raw bytes of `signedPreKey.publicKey` with `org.bouncycastle.math.ec.rfc8032.Ed25519.verify`.

Bouncy Castle is stricter than XEdDSA in exactly one direction: it rejects `s ≥ L`, while XEdDSA tolerates `L ≤ s < 2^253`. That only refuses a malleable encoding of an otherwise valid signature, which is the safe direction. The conversion and rejections are pinned with known-answer vectors from libsignal's `curve25519_test` (valid signature, flipped message, flipped signature, non-canonical `u`); the vectors are test data, not libsignal code.

`signatureScheme` exists so that a future native-Edwards client can be added without a new request field. In this epic `ed25519` is declared and rejected; it becomes acceptable only in the change that brings a client actually emitting it.

#### 2.9 Key bundle fetch

`GET /api/v1/users/{userId}/keys`

```json
{
  "userId": "9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f",
  "devices": [
    {
      "deviceId": "5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b",
      "registrationId": 1234,
      "identityKey": "Q2xpZW50IGlkZW50aXR5IGtleSwgMzIgYnl0ZXM=",
      "signatureScheme": "xeddsa",
      "signedPreKey": {
        "keyId": 7,
        "publicKey": "U2lnbmVkIHByZWtleSwgMzIgYnl0ZXM=",
        "signature": "RWQyNTUxOSBzaWduYXR1cmUsIDY0IGJ5dGVz..."
      },
      "oneTimePreKey": {
        "keyId": 1041,
        "publicKey": "T25lLXRpbWUgcHJla2V5LCAzMiBieXRlcw=="
      }
    }
  ]
}
```

| Rule | Detail |
|---|---|
| Per device | One entry per registered device of the user, including the caller's own device; the client filters out the device it is sending from. |
| Signed prekey | The entry with the highest `keyId` for that device. |
| One-time prekey | At most one unused prekey per device, marked consumed (`used_at`) in the same transaction that selects it (`FOR UPDATE SKIP LOCKED`), so two senders never receive the same one. When none remain, `oneTimePreKey` is `null` and a client may still build a session without it. **Every successful fetch consumes a prekey**, so `GET` is not safe to retry blindly: a client that loses the response has burned one prekey and must either proceed with the signed prekey alone or fetch again and accept the next one. |
| Unknown or empty user | `200 OK` with `devices: []`. Never `404`: the key service does not read `user-db` (ADR-0001) and must not become an oracle for which users exist. |
| No private material | No response field can carry a private key, and none is stored (§2.7). |
| Authorization | Any authenticated device may fetch any user's public bundle; that is what makes a first message possible. Rate limiting is deferred (§10). |

### 3. Idempotency

#### 3.1 The wire contract is `clientMessageId`

`clientMessageId` is the one idempotency input on `POST /api/v1/messages`. It lives in the body because it is semantic — it identifies the message the client intended to create, survives a crash, and is stored on the row. The `Idempotency-Key` header named in GAD §10 is not used by this endpoint; where an endpoint has no natural business key, `Idempotency-Key` is the header to use, and it maps to the same stored key. On `POST /messages`, a request that carries `Idempotency-Key` must have it equal to `clientMessageId`; a different value is `400 validation-failed`. That single rule makes the two names impossible to drift apart without silently ignoring one of them.

#### 3.2 Scope and store

The key is `(senderDeviceId, clientMessageId)`, unique across the whole message store, not scoped per conversation. It is enforced by a unique index in `message-db`; there is no Redis or other cache in the idempotency path. A duplicate is resolved by the database that owns the row, in the same transaction that would have created it.

Consequence: reusing a `clientMessageId` in a *different* conversation means the body differs, which is §3.4's conflict case, not a second message.

#### 3.3 Canonical body fingerprint

The row stores `request_hash`: SHA-256, lowercase hex, over the UTF-8 canonical JSON of exactly

```
{conversationId, contentType, envelopes:[{recipientDeviceId, ciphertext, keyMetadata}]}
```

with object keys sorted lexicographically, `envelopes` sorted by `recipientDeviceId`, no insignificant whitespace, and base64 strings compared as received. `clientMessageId` and sender identity are excluded because they are the key. A client that re-sends the same message must re-send the same `ciphertext` strings; a different encoding of the same bytes is a different body and is reported as a conflict.

#### 3.4 Replay and conflict

| Case | Status | Body |
|---|---|---|
| First request with this key | `201 Created` | The created message (§2.2). |
| Same key, identical canonical body | `200 OK` | The **original** message: same `messageId`, same `seq`, same `createdAt`. No new row, no new `seq`, no new event. |
| Same key, different canonical body | `409 Conflict` | Problem `idempotency-conflict` (§6). Nothing is written. |

There is no in-flight state and no expiry. Two concurrent requests with the same key are serialized by the unique index: the loser blocks until the winner commits, then reads the winner's row and takes the `200` or `409` path. If the winner rolled back, the loser inserts and returns `201`.

#### 3.5 Consequences to accept

- Idempotency keys live as long as the message row. After retention deletes a message (epic #16), the key is gone and a late retry creates a *new* message with a new `seq`. Retention must therefore not be combined with replay expectations; epic #16 owns that seam.
- `clientMessageId` is not a deduplication guarantee across devices: two devices of the same user may legitimately choose the same string, and both messages are stored because the scope includes the device.

### 4. Sequence and ordering

`seq` is a per-conversation, gapless-at-allocation, monotonically increasing integer starting at 1. It is allocated **inside** the send transaction from a row-locked per-conversation counter:

```sql
UPDATE conversation_sequences
   SET last_seq = last_seq + 1
 WHERE conversation_id = :conversationId
RETURNING last_seq;
```

The counter row lock is held until the transaction commits, so `seq` order and commit order agree per conversation, and a rollback returns the number rather than leaving a hole.

| Property | Guarantee |
|---|---|
| Monotonic per conversation | Yes, strictly increasing. |
| Gaps at allocation | None. The counter is only advanced by a transaction that also inserts the message. |
| Gaps in visible history | Possible only after retention deletion (epic #16). Allocation itself is gap-free: a rollback returns the number, and a replay never allocates. Clients must never assume `seq + 1` exists. |
| Replay of a duplicate | Returns the original `seq`. Never allocates a second one. |
| Cross-conversation order | None, and none is promised. |
| Consumer ordering | Per conversation: events for one conversation appear on the broker in ascending `seq` (§8.5). |
| Contention | Sends to one conversation serialize on that counter row. At D-012's 20 participants this is not a bottleneck; if the send p95 budget in the epic design breaks, the fix is a conversation-level batched allocator, not a global sequence. |

`seq` is a routing and ordering token, not an idempotency token: a client that has already sent `seq = 41` must deduplicate its own view by `clientMessageId`/`messageId`, because another device may also be sending.

### 5. History and long-poll

`GET /api/v1/conversations/{conversationId}/messages`

| Parameter | Type | Default | Rule |
|---|---|---|---|
| `beforeSeq` | integer ≥ 1 | absent | Exclusive upper bound: returns messages with `seq < beforeSeq`, the page ending at the newest below it. |
| `afterSeq` | integer ≥ 0 | absent | Exclusive lower bound: returns messages with `seq > afterSeq`, ascending. `0` means "from the beginning". |
| `wait` | integer seconds 0–30 | `0` | Only valid with `afterSeq`; otherwise `400 validation-failed`. Holds the request until a message arrives or the wait expires. |
| `limit` | integer 1–100 | `50` | Page size. |

`beforeSeq` and `afterSeq` are mutually exclusive (`400`). With neither, the endpoint returns the newest `limit` messages of the conversation. Messages are always returned in ascending `seq` order regardless of direction. The endpoint sets no cache headers; a client's cursor, not a cache, is what makes a repeat harmless.

```json
{
  "conversationId": "0f9c2a5e-7b41-4f0d-9c2a-5e7b41f0d9c2",
  "messages": [
    {
      "messageId": "a3f1c9d2-6b84-4e0a-9d71-2c5f8a4b1e63",
      "seq": 42,
      "senderUserId": "9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f",
      "senderDeviceId": "5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b",
      "clientMessageId": "8f14e45f-ceea-467f-a1b2-0d3c4b5a6e7f",
      "contentType": "CIPHERTEXT",
      "createdAt": "2026-12-02T10:15:30.123Z",
      "envelope": {
        "recipientDeviceId": "7c3f2a10-9b8d-4c5e-a1f2-3b4c5d6e7f80",
        "ciphertext": "AwgAEn8Q3rT0bq9k...Base64WithPadding...",
        "keyMetadata": { "scheme": "signal-v1", "messageType": "WHISPER" }
      }
    }
  ],
  "hasMore": false,
  "nextBeforeSeq": 42,
  "nextAfterSeq": 42
}
```

| Response field | Rule |
|---|---|
| `messages[].envelope` | The entry addressed to **the caller's device**, or `null` when that device has none (it authored the message, or an older message predates the device). The server never returns another device's envelope. |
| `hasMore` | `true` when a further page exists in the requested direction. |
| `nextBeforeSeq` | `seq` of the first (oldest) message returned, to pass as `beforeSeq` for the next older page; `null` when the page is empty. |
| `nextAfterSeq` | `seq` of the last (newest) message returned, to pass as `afterSeq` for the next newer page or long-poll. On an empty page it is the request's `afterSeq`, unchanged; when the request carried no cursor it is `null`. It is never `null` for a request that supplied `afterSeq`, so a long-poll loop cannot lose its place. |
| Empty page / wait timeout | `200 OK`, `messages: []`, `hasMore: false`, `nextBeforeSeq: null`, and `nextAfterSeq` **echoing the request's `afterSeq`** so the client keeps its position (`null` when the request carried no `afterSeq`). For an empty conversation with `afterSeq=0`, that is `0`. |

A cursor for an empty conversation is therefore `0`, not "absent": `?afterSeq=0&wait=30` waits for the first message, and the timeout response returns `nextAfterSeq: 0`.

Implementation bounds: the service holds one servlet request thread per waiting client and re-queries at most once per second without an open transaction, for at most `wait` seconds. At the demo's scale (tens of clients) that is cheaper than the alternatives; the upgrade path is SSE in epic #20. The gateway route for this endpoint must not set a response timeout below 35 seconds, or long-poll breaks at the edge with no error in the service.

### 6. Errors

Every error response produced by a PhoenixSeal service, or by the gateway's own filters, has media type `application/problem+json` (RFC 7807) and this shape:

```json
{
  "type": "urn:phoenixseal:problem:idempotency-conflict",
  "title": "Idempotency key reused with a different body",
  "status": 409,
  "detail": "clientMessageId 8f14e45f-ceea-467f-a1b2-0d3c4b5a6e7f was first used with a different message body",
  "instance": "/api/v1/messages",
  "code": "idempotency-conflict",
  "correlationId": "4c2b8e0d-5f1a-4b7c-9d3e-6a8b0c2d4e6f"
}
```

A `validation-failed` example, the only code that carries `errors[]`:

```json
{
  "type": "urn:phoenixseal:problem:validation-failed",
  "title": "Request validation failed",
  "status": 400,
  "detail": "The request body is not acceptable",
  "instance": "/api/v1/messages",
  "code": "validation-failed",
  "correlationId": "4c2b8e0d-5f1a-4b7c-9d3e-6a8b0c2d4e6f",
  "errors": [
    { "pointer": "/envelopes/0/ciphertext", "code": "too-large", "detail": "decoded length 24576 exceeds 16384 bytes" }
  ]
}
```

| Field | Required | Rule |
|---|---|---|
| `type` | yes | `urn:phoenixseal:problem:<code>`. Never `about:blank`. |
| `title` | yes | One short sentence, stable per code, safe to show a user. |
| `status` | yes | Duplicates the HTTP status. |
| `detail` | yes | Human-readable, request-specific, authored from constants. **Never** contains ciphertext, plaintext, key material, tokens, stack traces, SQL, or peer hostnames. |
| `instance` | yes | The request path, without query string. |
| `code` | yes | The stable machine code from the catalog below. This is what clients branch on; `type` is derived from it. |
| `correlationId` | yes | Same value as the `X-Correlation-ID` response header (§7). |
| `errors` | only for `validation-failed` | Array of `{pointer, code, detail}`. `pointer` is an RFC 6901 JSON Pointer into the request body (`/envelopes/0/ciphertext`); for a query-string failure it is the parameter name prefixed `?` (`?wait`), because a query value has no body position. `code` is a short kebab-case token (`required`, `too-large`, `invalid-format`, `unknown-field`, `not-allowed`). `detail` follows the same no-secrets rule. |

Catalog for the walking skeleton:

| `code` | HTTP | Emitted when | Extra requirement |
|---|---|---|---|
| `validation-failed` | 400 | Body or query fails schema, enum, range, well-formedness, or carries an unknown field | `errors[]` present and non-empty |
| `unauthorized` | 401 | Token missing, malformed, expired, wrong issuer, or wrong signature | `WWW-Authenticate: Bearer`; never echo the token |
| `forbidden` | 403 | Caller is not a member of the conversation; later also sender blocked (epic #12); a user publishing keys for another user | No membership leak beyond the ids the caller already holds |
| `not-found` | 404 | Conversation id unknown to the message store; route unknown | One message for both, so ids cannot be probed |
| `idempotency-conflict` | 409 | Same `(senderDeviceId, clientMessageId)` with a different canonical body (§3.4) | Nothing written |
| `payload-too-large` | 413 | Body > 4 MiB, or a decoded `ciphertext` outside 1–16,384 bytes | Reported before the transaction; no `errors[]` — `detail` names the offending field |
| `unsupported-media-type` | 415 | Request `Content-Type` is not `application/json` | No body echo |
| `rate-limited` | 429 | Gateway limit exceeded | `Retry-After` in whole seconds. Declared here; not emitted by the skeleton (§10 deferral) |
| `internal-error` | 500 | Unhandled exception | Fixed `detail`; the correlation ID is the only diagnostic returned |
| `service-unavailable` | 503 | Database unreachable, or migrations not applied | Readiness is red at the same time |
| `method-not-allowed` | 405 | Defined verb not supported on a known path | `Allow` header |

Framework-generated errors must be mapped into this shape: the gateway's no-route 404, the message service's 415 and 405, and validation failures must all pass through the same handler. A response whose body is not `application/problem+json` is a defect in any of these services, and clients must not be expected to parse one.

`error` `detail` strings are authored constants, never `Throwable.getMessage()`. This is the single most likely place for a ciphertext fragment or a SQL fragment to reach a public client, and it is forbidden.

### 7. Correlation

`X-Correlation-ID` is the one trace key across the skeleton. It is not a substitute for distributed tracing (OpenTelemetry arrives with epic #23); it is what makes a public-repo bug report reconcilable.

| Rule | Detail |
|---|---|
| Format | 16–64 characters from `A-Z a-z 0-9 . _ -`. |
| Generation | The gateway generates a v4 UUID when the header is absent or invalid. A service called without the header (tests, direct calls) generates one itself. |
| Precedence | First valid value wins. Downstream hops never regenerate a valid incoming value. |
| Propagation | Gateway → service as the same request header; service → event as the envelope field `correlationId` and a Kafka record header. |
| Response | Always echoed as `X-Correlation-ID`, on success and on error, including `problem.correlationId`. |
| Logging | Bound to the logging context (SLF4J MDC key `correlationId`) before any request work, so every log line carries it without per-call plumbing. |
| Log content | `correlationId`, method, path, status, duration in ms, `userId`, `deviceId`, and `messageId` if one was produced. Never the `Authorization` header, request bodies, response bodies, ciphertext, or key material. |
| Trust | Services trust the header because only the gateway is reachable from outside; a service must not treat it as authenticated identity. |

An invalid `X-Correlation-ID` is replaced, not rejected: a broken trace header must not fail a send.

### 8. Events

#### 8.1 Naming and versioning

An event's **type** is `<entity>.<action>` and its **version** is a positive integer carried in its own field. The **canonical name** is `<entity>.<action>.v<version>`, and that canonical name is the topic name.

| Concept | Value for this epic |
|---|---|
| `type` | `message.created` |
| `version` | `1` |
| Canonical name | `message.created.v1` |
| Topic | `message.created.v1` |

The version appears once as a field and once as the topic suffix; the rule that joins them is the contract. A `v2` is a new type *and* a new topic, so old and new consumers coexist during a transition. Retired version suffixes are never reused.

#### 8.2 Envelope

```json
{
  "eventId": "6b1f0a2c-9d3e-4f5a-8b7c-0d1e2f3a4b5c",
  "type": "message.created",
  "version": 1,
  "occurredAt": "2026-12-02T10:15:30.123Z",
  "producer": "message-service",
  "correlationId": "4c2b8e0d-5f1a-4b7c-9d3e-6a8b0c2d4e6f",
  "conversationId": "0f9c2a5e-7b41-4f0d-9c2a-5e7b41f0d9c2",
  "payload": {
    "messageId": "a3f1c9d2-6b84-4e0a-9d71-2c5f8a4b1e63",
    "seq": 42,
    "senderUserId": "9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f",
    "senderDeviceId": "5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b",
    "clientMessageId": "8f14e45f-ceea-467f-a1b2-0d3c4b5a6e7f",
    "contentType": "CIPHERTEXT",
    "createdAt": "2026-12-02T10:15:30.123Z",
    "recipientDeviceIds": ["7c3f2a10-9b8d-4c5e-a1f2-3b4c5d6e7f80"]
  }
}
```

| Field | Rule |
|---|---|
| `eventId` | Server-generated v4 UUID, unique per publication attempt. Consumer dedupe key. |
| `type` | `message.created`. |
| `version` | `1`. |
| `occurredAt` | The message's `createdAt`, so the event cannot contradict the row. |
| `producer` | `spring.application.name` of the emitting service (`message-service`). |
| `correlationId` | The send request's correlation ID. |
| `conversationId` | Repeated outside `payload` because it is the partition key and the only field every consumer needs. |
| `payload` | Type-specific; see §8.3. |

`payload` starts at `messageId`; `conversationId` appears once, at the envelope level, so a consumer cannot see two sources of truth for the partition key.

#### 8.3 `message.created.v1` payload

| Field | Rule |
|---|---|
| `messageId` | The created message. |
| `seq` | Ascending per conversation; lets a consumer detect a gap. |
| `senderUserId`, `senderDeviceId` | Who sent it, for authorization and display. |
| `clientMessageId` | Echo, so a consumer can correlate with the sender's optimistic state. |
| `contentType` | Always `CIPHERTEXT` in v1. |
| `createdAt` | Identical to the envelope's `occurredAt`. |
| `recipientDeviceIds` | Sorted, de-duplicated list derived from the envelope list. A hint for per-device fanout. Not a device-registry authority; a device removed between send and consume may still appear. |

#### 8.4 No ciphertext on the broker

The event carries **no ciphertext and no `keyMetadata`**. Consumers that need the bytes (realtime push in epic #20, for example) fetch them from the Message Service under their own credentials. The reasons: the broker never holds message content, events stay small and cheap to retain, and one authorization path serves both clients and internal consumers. The cost is one extra call per fanout, which the skeleton does not pay because it has no production consumer.

Envelope counts and byte sizes are already visible to the server (GAD §4) and are not treated as content here; they are still not put on the event, because no consumer needs them.

#### 8.5 Publication, ordering, and dedupe

| Property | Rule |
|---|---|
| Broker | Redpanda, Kafka protocol, topic per event type, 3 partitions, replication factor 1 locally. Topics are declared in code and created by an admin client on startup. |
| Partition key | `conversationId` (UTF-8 string). All events for one conversation land on one partition, in publication order. |
| Record headers | `eventId`, `type`, `version`, `correlationId`, all UTF-8 strings (`version` is its decimal form, `"1"`). The value is the envelope JSON; the key is `conversationId`. |
| Producer settings | `acks=all`, idempotent producer enabled. |
| Delivery | At-least-once. A relay crash between broker acknowledgement and marking the row published re-publishes the same `eventId`. |
| Consumer dedupe | `(consumer, eventId)` primary key in the consumer's own store, inserted in the **same transaction** as the consumer's side effect; `ON CONFLICT DO NOTHING` and zero affected rows means "already handled". Dedupe lives in the consumer's transaction, never in a separate cache. |
| Ordering, per conversation | Published in ascending `seq`, because the per-conversation counter serializes commits and the outbox is drained in insert order. |
| Ordering, cross-conversation | None. |
| Head-of-line rule | The relay stops its batch at the first publish failure and retries that row with backoff; it never skips ahead. One sick row delays other conversations; it never reorders a conversation. |
| Event schema changes | Additive fields only within `v1`; consumers ignore unknown fields. Removing or re-meaning a field is `v2` with a new topic and a dual-publish window. |

The relay drains the outbox in batches ordered by the outbox row id, marks `published_at` after the broker acknowledgement, and records `attempts` and `last_error` on failure. This is the mechanism story #10 must prove; the exact SQL is the story's business, the properties above are this ADR's.

Proof of `exactly one` in this epic uses a test-scope consumer that implements §8.5's dedupe. No production consumer is built here.

### 9. Health and readiness

Every service exposes the actuator health endpoints already configured in its `application.yml`, plus the two probe groups:

| Endpoint | Proves | Notes |
|---|---|---|
| `GET /actuator/health/liveness` | The process is running and its internal state is sound | Backed by `livenessState`. Never depends on a remote system, so a broker outage does not restart pods. |
| `GET /actuator/health/readiness` | The service can serve its own API | Gateway: `readinessState` only. Key and Message: `readinessState` + `db`. |
| `GET /actuator/health` | Aggregate, for humans and the compose check | Includes `db` and, in Message Service, a `broker` indicator. |

Rules:

- Readiness must not cascade to other services. The gateway stays ready when Message Service is down, because a gateway that marks itself unready on a downstream failure removes the last thing that can report the failure.
- The broker does not gate Message Service readiness. A send only needs the database and the same transaction as the outbox row; with the broker down, sends still succeed and the outbox accumulates. Broker health is an aggregate indicator and an alerting signal, not a readiness gate. The smoke check makes publication a hard assertion instead.
- `management.endpoint.health.probes.enabled: true` must be set explicitly; probe endpoints are not on by default outside a Kubernetes-detected environment, and this epic is compose-only.
- Health detail stays hidden (`show-details: never`) so a public demo cannot leak connection strings.
- The compose smoke check asserts, in order: gateway liveness `UP`; key and message readiness `UP`; a send returns `201`; an identical retry returns `200` with the same `messageId` and `seq`; history returns the message with an envelope for the recipient device and `null` for the sending device; exactly one `message.created.v1` for that `messageId` appears on the topic within 10 seconds.

### 10. Contract change rules

- This ADR is normative. `contract.yaml` beside the epic design is a hand-maintained mirror; where the two disagree, the ADR wins and the YAML is a defect. Both change in the same pull request, with the pinned shape tests.
- Additive changes (new optional request field, new response field, new event payload field, new problem code) amend this ADR in place and keep `v1`.
- Breaking changes (new required field, removed field, changed meaning, changed status code, changed media type) require `v2` for events and `/api/v2` for HTTP, a new ADR that supersedes the affected sections here, and a dual-publish or dual-serve window. They are never made by rewriting a section silently.
- Retired event names and versions are never reused, and a retired version is not re-published after the window closes.
- Declared but not yet emitted in this epic: `rate-limited` (429, no limiter exists yet) and the `forbidden` block case (blocks arrive with epic #12). They are fixed now so the skeleton's clients branch on a stable catalog. `service-unavailable` is emitted from the commit that first connects a service to its database.

## Consequences

- Three tickets can be written and built without inventing shapes: #9 derives the send, history, key-bundle, and error contracts; #10 derives the outbox row and the event; later epics consume `message.created.v1` without renegotiating it.
- The server is provably ignorant of content: there is no field to carry plaintext and no column to store it. The cost is that a client which wants richer content types must version `contentType` in a later ADR, not extend this one.
- Clients must encrypt to the sender's other devices, and must tolerate `envelope: null` in their own history. A client that assumes one envelope per user will silently fail multi-device delivery.
- Publication is at-least-once, so every future consumer must carry the `(consumer, eventId)` dedupe from its first line. A consumer written without it will double-process after a relay crash, and the failure is rare enough to reach production.
- A single conversation's sends serialize on one row. That is fine at 20 participants and will show up as a latency wall before it shows up as a correctness bug.
- Long-poll costs one held request thread per waiting client for up to 30 seconds. Acceptable at demo scale, wrong at scale, and replaced by SSE in epic #20.
- Idempotency keys age out with the message rows. Retention and idempotency have an unclosed seam, recorded for epic #16.
- The 4 MiB request and 16 KiB per-envelope ciphertext bounds are enforced in one service, so a gateway change cannot silently loosen them. The 4 MiB bound is sized so that a legal 100-envelope message is always acceptable; it is not an open door, since the per-envelope and envelope-count caps bind first.
- A client must emit XEdDSA for `signedPreKey.signature`; a native-Edwards client waits for the change that adds `ed25519` acceptance. The server's conversion is four operations plus two rejections, pinned by test vectors, so supporting the Signal default costs little.

## Alternatives considered

- **`Idempotency-Key` header as the wire contract, `clientMessageId` as an internal field.** Rejected: the key has to be stored on the row and read back in history, and two names for one fact is exactly the drift this ADR exists to prevent.
- **Redis for idempotency.** Rejected: it reintroduces a second consistency domain next to the transaction that already owns the row, and adds a failure mode (cache lost, key replayed) that the unique index does not have.
- **Postgres sequence for `seq`.** Rejected: sequences are non-transactional, so a rolled-back send burns a number and leaves a hole that no retention policy explains. A row-locked counter returns the number on rollback, which is what makes "one `seq` per message, ever" true at the allocator.
- **One topic for all event types.** Rejected: it forces every consumer to filter by type, muddles retention policy per type, and makes the version suffix meaningless. One topic per canonical name is boring and scales to the few events this MVP needs.
- **Ciphertext on `message.created.v1`.** Rejected: the broker would become a second copy of message content, with different retention and different access control. Consumers fetch under their own credentials instead.
- **200 for both create and replay (Stripe-style).** Rejected as the default: the epic's acceptance test wants to distinguish "new" from "replayed" without reading the body, and the status line is the cheapest place to encode it. The body stays identical either way.
- **Returning every device's envelope in history.** Rejected: the caller can only decrypt its own, so the rest is dead weight and enlarges responses by the device count.
- **Offset pagination.** Rejected by GAD §10 and by the fact that retention deletion would shift offsets under a client.
- **W3C `traceparent` instead of `X-Correlation-ID`.** Deferred, not rejected: `traceparent` is the right long-term header once OpenTelemetry lands (epic #23), but it does not exist yet in any service and would impose W3C parsing on the skeleton for no gain. `X-Correlation-ID` is the one key until then.
- **Server-side validation that `recipientDeviceId` values are real devices of real members.** Not possible in this epic without reading another service's store (forbidden by ADR-0001) or a device registry (epic #12). Structural validation only; the gap is named in the epic design rather than hidden.
- **Store the signed-prekey signature without verifying it.** Rejected: it accepts a bundle whose signature, public key, and identity key disagree, and it removes the one check the server can make before a device registry exists. A verifier that cannot be tested is worse than an explicit gap.
