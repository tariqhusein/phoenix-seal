# PhoenixSeal Realtime WebSocket Contract

## Overview

This document describes the WebSocket contract for PhoenixSeal's realtime push functionality. The WebSocket endpoint enables connected devices to receive message events, presence updates, and conversation changes without polling.

**Base URL:** `wss://api.phoenixseal.example.com/ws` (production)  
**Local URL:** `ws://localhost:8080/ws` (development)

## Authentication

### Handshake

The WebSocket connection is established via an HTTP upgrade request with a Keycloak JWT in the `Authorization` header:

```
GET /ws HTTP/1.1
Host: api.phoenixseal.example.com
Upgrade: websocket
Connection: Upgrade
Authorization: Bearer <jwt-token>
Sec-WebSocket-Version: 13
Sec-WebSocket-Key: <base64-encoded-nonce>
```

### Token Requirements

The JWT must contain the following claims:

| Claim | Required | Description |
|-------|----------|-------------|
| `sub` | Yes | User UUID (must be valid UUID format) |
| `dev` | Yes | Device UUID (must be valid UUID format) |
| `exp` | Yes | Expiration timestamp (numeric, strict - no clock skew) |
| `realm_access.roles` | No | Must NOT contain `service` role |

### Authentication Responses

| Scenario | HTTP Status | WebSocket Close Code | Problem Code | Detail |
|----------|-------------|---------------------|--------------|--------|
| Valid token | 101 Switching Protocols | - | - | Connection accepted |
| Missing/malformed token | 401 | - | `UNAUTHENTICATED` | Authentication required |
| Invalid signature/issuer | 401 | - | `INVALID_TOKEN` | Invalid token |
| Expired token | 401 | - | `TOKEN_EXPIRED` | Access token expired |
| Missing `dev` claim | 401 | - | `INVALID_TOKEN` | Missing dev claim |
| Non-UUID `sub`/`dev` | 401 | - | `INVALID_TOKEN` | Invalid claim format |
| Service token (`service` role) | 403 | - | `FORBIDDEN` | Service tokens not allowed |
| Keycloak/JWKS unavailable | 503 | - | `IDENTITY_PROVIDER_DOWN` | Identity provider temporarily unavailable |

All error responses follow RFC 7807 `application/problem+json` format with `Retry-After` header where applicable.

## Connection Lifecycle

### Single Socket Per Device

Each device (`userId` + `deviceId` pair) may have at most **one** active WebSocket connection. When a new authenticated connection is established for an already-connected device:

1. The previous connection is closed with code `4409` (Replaced)
2. The new connection becomes the active one
3. Pushes are only sent to the new connection

### Keepalive

- **Ping interval:** 30 seconds (server → client)
- **Expected pong:** Client must respond with text frame `"pong"`
- **Missed pongs threshold:** 2 consecutive missed pongs (~60 seconds)
- **Close code on keepalive timeout:** `4408`

### Idle Timeout

- **Idle threshold:** 120 seconds with no application frames (inbound or outbound)
- **Close code on idle timeout:** `4400`
- Ping/pong frames do NOT count as application activity

### Token Expiry

- Token `exp` is checked periodically (every second)
- When token expires, connection is closed with code `4401`
- Client must refresh token and reconnect

### Reconnection

After any disconnect (keepalive, idle, token expiry, network), the client should:

1. Refresh token if needed (for `TOKEN_EXPIRED` or `4401`)
2. Reconnect to `/ws` with new token
3. Pull missed history via `GET /api/v1/conversations/{id}/messages?afterSeq={lastSeq}&wait=30`
4. Resume live push

**No server-side replay:** The server never replays missed events. Catch-up is always via history/long-poll.

## Frame Format

### Server → Client (Push)

All server pushes are JSON text frames containing a canonical **EventEnvelope**:

```json
{
  "eventId": "6b1f0a2c-9d3e-4f5a-8b7c-0d1e2f3a4b5c",
  "type": "message.created",
  "version": 1,
  "occurredAt": "2026-12-17T10:15:30.123Z",
  "producer": "message-service",
  "correlationId": "4c2b8e0d-5f1a-4b7c-9d3e-6a8b0c2d4e6f",
  "conversationId": "0f9c2a5e-7b41-4f0d-9c2a-5e7b41f0d9c2",
  "payload": { ... }
}
```

### Client → Server

| Frame | Purpose |
|-------|---------|
| `"pong"` | Response to server ping (keepalive) |
| Other | Ignored (reserved for future use) |

## Event Types

The following event types are pushed over the WebSocket connection:

### Message Events

| Event Type | Topic | Payload | Audience |
|------------|-------|---------|----------|
| `message.created` | `message.created.v1` | `MessageCreatedV1` | Conversation participants (except sender's own device) |
| `message.status` | `message.status.v1` | `MessageStatusV1` | Conversation participants |
| `message.deleted` | `message.deleted.v1` | `MessageDeletedV1` | Conversation participants |

### Conversation Events

| Event Type | Topic | Payload | Audience |
|------------|-------|---------|----------|
| `conversation.conversation.created` | `conversation.conversation.created.v1` | `ConversationCreatedV1` | Conversation participants |
| `conversation.conversation.updated` | `conversation.conversation.updated.v1` | `ConversationUpdatedV1` | Conversation participants |
| `conversation.conversation.retention.updated` | `conversation.conversation.retention.updated.v1` | `ConversationRetentionUpdatedV1` | Conversation participants |
| `conversation.participant.added` | `conversation.participant.added.v1` | `ParticipantAddedV1` | Conversation participants |
| `conversation.participant.removed` | `conversation.participant.removed.v1` | `ParticipantRemovedV1` | Conversation participants |
| `conversation.participant.left` | `conversation.participant.left.v1` | `ParticipantLeftV1` | Conversation participants |
| `conversation.record.requested` | `conversation.record.requested.v1` | `ConversationRecordRequestedV1` | Conversation participants |
| `conversation.record.approved` | `conversation.record.approved.v1` | `ConversationRecordApprovedV1` | Conversation participants |
| `conversation.record.declined` | `conversation.record.declined.v1` | `ConversationRecordDeclinedV1` | Conversation participants |
| `conversation.record.revoked` | `conversation.record.revoked.v1` | `ConversationRecordRevokedV1` | Conversation participants |
| `conversation.create.blocked` | `conversation.create.blocked.v1` | `{blockerId, blockedId}` | Blocked user only |

### Presence Events

| Event Type | Topic | Payload | Audience |
|------------|-------|---------|----------|
| `user.presence` | `presence.events` (raw) → wrapped as `user.presence.v1` | `UserPresenceV1` | Self + connected ACCEPTED contacts only |

**Note on presence:** Presence updates are only pushed to:
1. The user themselves (all their connected devices)
2. Other connected users who have an `ACCEPTED` contact status with the presence user

Contacts with `PENDING`, `BLOCKED`, or `NOT_FOUND` status do NOT receive presence updates.

### Media Events

Future media events (e.g., `media.uploaded.v1`) will carry only the `mediaId` reference — **never** media bytes, ciphertext, or plaintext.

## Payload Schemas

### MessageCreatedV1

```json
{
  "messageId": "a3f1c9d2-6b84-4e0a-9d71-2c5f8a4b1e63",
  "seq": 42,
  "senderUserId": "9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f",
  "senderDeviceId": "5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b",
  "clientMessageId": "8f14e45f-ceea-467f-a1b2-0d3c4b5a6e7f",
  "contentType": "CIPHERTEXT",
  "createdAt": "2026-12-17T10:15:30.123Z",
  "recipientDeviceIds": ["7c3f2a10-9b8d-4c5e-a1f2-3b4c5d6e7f80"]
}
```

### MessageStatusV1

```json
{
  "userId": "9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f",
  "conversationId": "0f9c2a5e-7b41-4f0d-9c2a-5e7b41f0d9c2",
  "messageSeq": 42,
  "previousStatus": "SENT",
  "newStatus": "DELIVERED",
  "deviceStatuses": [
    {"deviceId": "7c3f2a10-9b8d-4c5e-a1f2-3b4c5d6e7f80", "status": "DELIVERED"}
  ]
}
```

### MessageDeletedV1

```json
{
  "conversationId": "0f9c2a5e-7b41-4f0d-9c2a-5e7b41f0d9c2",
  "messageSeq": 42,
  "deletedAt": "2026-12-17T10:20:00.000Z",
  "reason": "RETENTION_EXPIRY"
}
```

### UserPresenceV1

```json
{
  "userId": "9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f",
  "newPresence": "ONLINE",
  "changedAt": "2026-12-17T10:15:30.123Z"
}
```

## Close Codes

| Code | Name | Description |
|------|------|-------------|
| `1000` | Normal | Clean closure |
| `1001` | Going Away | Server shutting down |
| `1008` | Policy Violation | Authentication/authorization failure |
| `4400` | Idle Timeout | No application frames for 120s |
| `4401` | Token Expired | JWT `exp` has passed |
| `4408` | Keepalive Timeout | 2 consecutive missed pongs |
| `4409` | Replaced | New connection for same device |

## Rate Limiting

- **Limit:** 10 authenticated connection attempts per 60 seconds per device
- **Scope:** Rolling window per `(userId, deviceId)`
- **Excess attempts:** Refused before WebSocket upgrade with HTTP 429
- **Response:** `application/problem+json` with code `rate-limited` and `Retry-After` header
- **Existing connections:** Unaffected by rate limiting

## Long-Poll Fallback

The WebSocket push is an optimization. The **permanent fallback** is long-poll via REST:

```
GET /api/v1/conversations/{conversationId}/messages?afterSeq={lastSeq}&wait=30
```

- Returns identical message data in the same `seq` order
- `wait` parameter (0-30s) holds the request until new messages arrive
- Clients may use long-poll exclusively or as reconnect catch-up
- No server-side replay on WebSocket; long-poll is the source of truth for catch-up

## Deduplication

Clients must deduplicate messages using:
- `seq` (per-conversation monotonic integer)
- `eventId` (globally unique per event publication)

Overlap between push and long-poll, or reconnect races, may cause duplicates. Deduplication is a **client responsibility**.

## Parity Guarantees

| Property | Push | Long-Poll |
|----------|------|-----------|
| Message order | `seq` ascending | `seq` ascending |
| Message set | Identical | Identical |
| Metadata | Identical | Identical |
| Ciphertext | Not pushed (fetch via REST) | Included in envelope |

## Security

- **No plaintext/ciphertext/keys in push:** Event payloads never contain `ciphertext`, `plaintext`, `privateKey`, `mediaBytes`, or similar sensitive fields
- **Forbidden keys dropped:** Server sanitizes events, dropping forbidden keys with sanitized log
- **Participant filtering:** Events only pushed to current conversation participants (fail-closed on lookup error)
- **Contact filtering:** Presence only to ACCEPTED contacts
- **No cross-service DB access:** Gateway queries conversation-service and user-service via internal APIs

## Metrics

The following Prometheus metrics are exposed at `/actuator/prometheus`:

| Metric | Type | Labels | Description |
|--------|------|--------|-------------|
| `phoenixseal.realtime.push.latency` | Timer | `eventType` | Push latency (p50, p95) |
| `phoenixseal.realtime.sockets.active` | Gauge | - | Active WebSocket connections |
| `phoenixseal.realtime.sockets.per_device.max` | Gauge | - | Max sockets per device (always 1) |
| `phoenixseal.realtime.auth.refused` | Counter | - | Auth refusals at connect |
| `phoenixseal.realtime.rate_limit.refused` | Counter | - | Rate limited connections |
| `phoenixseal.realtime.keepalive.timeout` | Counter | - | Connections closed for missed pongs |
| `phoenixseal.realtime.idle.close` | Counter | - | Connections closed for idle timeout |
| `phoenixseal.realtime.token_expiry_close` | Counter | - | Connections closed for token expiry |
| `phoenixseal.realtime.events.dispatched` | Counter | `type` | Events dispatched to sockets |
| `phoenixseal.realtime.events.dropped` | Counter | `reason` | Events dropped (validation, forbidden keys) |
| `phoenixseal.realtime.kafka.consumed` | Counter | `topic` | Kafka messages consumed |
| `phoenixseal.realtime.kafka.errors` | Counter | `topic` | Kafka processing errors |

## Implementation Notes for Clients

1. **Always implement long-poll fallback** — WebSocket may be unavailable
2. **Track `seq` per conversation** — Use for catch-up and deduplication
3. **Handle all close codes** — Reconnect with exponential backoff
4. **Respond to ping with "pong"** — Within 30 seconds
5. **Refresh tokens proactively** — Before `exp` to avoid `4401`
6. **Deduplicate by `seq`/`eventId`** — Push + long-poll overlap is normal
7. **Fetch ciphertext via REST** — Push only contains metadata; use `GET /messages` for envelopes

## Versioning

- This contract is **v1**
- Additive changes (new event types, new optional payload fields) stay in v1
- Breaking changes require v2 with new WebSocket path (`/ws/v2`) and dual-serve window
- Event envelope versioning follows ADR-0002: `type` + `version` = canonical topic name