# PhoenixSeal local end-to-end suite (IntelliJ HTTP Client)

This folder is the runnable demo of every implemented PhoenixSeal feature against the
local Compose stack. Files are [IntelliJ HTTP Client](https://www.jetbrains.com/help/idea/http-client-in-product.html)
`.http` files; VS Code users can run them with the REST Client extension (assertion
scripts are IntelliJ-specific).

## Prerequisites

1. **Bring the stack up** (Windows + Podman):

   ```powershell
   $env:DOCKER_HOST='npipe:////./pipe/podman-machine-default'
   podman compose -f infra/compose/docker-compose.yml up -d --build
   ```

   All eight services build from source; wait until every container is `healthy`
   (first build takes several minutes).

2. **Select the `local` environment** in the HTTP Client environment picker.
   All URLs, seeded IDs and credentials come from `http-client.env.json`.

3. **Run the files in order, in one session** — later files use global variables
   (`conversation_id`, `msg1_seq`, `media_id`, ...) set by earlier ones:

   | # | File | Covers |
   |---|------|--------|
   | 00 | `00-health-and-auth.http` | Gateway + direct service health, Keycloak tokens for alice/bob/charlie, 401/INVALID_TOKEN negatives |
   | 01 | `01-user.http` | `/me`, profile, contact settings (mutual approval), contact add/accept/decline, blocks, device register/remove, spoofed-header rejection |
   | 02 | `02-keys.http` | Key bundle publish (per-device, signed prekey, one-time prekeys), fetch, ownership + validation negatives |
   | 03 | `03-conversations.http` | 1:1/group creation, listing, metadata + retention policy PATCH, participant lifecycle, record request approve/decline/revoke, blocked/pending 1:1 creation gates |
   | 04 | `04-messages.http` | Send with idempotency (201/200/409), keyset history + long-poll, per-device envelopes, receipts (DELIVERED/READ), per-recipient status, membership + validation negatives |
   | 05 | `05-media.http` | Presigned upload -> direct-to-MinIO PUT -> confirm -> download URL -> send with `mediaId`, size/ownership/confirm-order negatives, internal media API |
   | 06 | `06-presence.http` | Heartbeat, own/contact presence, contacts presence page, TTL/device-ownership negatives |
   | 07 | `07-retention.http` | Retention policy application, message-service internal retention run, retention-worker admin trigger |
   | 08 | `08-realtime.http` | WebSocket handshake security contract + live `/ws` walkthrough |

   A re-run in the same session is safe: the suites clean up their own state
   (blocks, contacts, devices, temp conversations), and Keycloak IDs are stable.

## Seeded identities

| User | Password | User ID | Primary device ID |
|------|----------|---------|--------------------|
| alice | `password` | `11111111-1111-4111-8111-111111111111` | `aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa` |
| bob | `password` | `22222222-2222-4222-8222-222222222222` | `bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb` |
| charlie | `password` | `33333333-3333-4333-8333-333333333333` | `cccccccc-cccc-4ccc-8ccc-cccccccccccc` |

Keycloak is at `http://localhost:8088` (admin `admin`/`admin`), realm `phoenixseal`.
Tokens carry the fixed `sub` + `dev` claims above, so the gateway-injected
`X-User-Id`/`X-Device-Id` match the seeded rows.

## Rules the suite follows

- **User-facing traffic always goes through the gateway** at `http://localhost:8080`.
- Direct service calls (ports 8081-8090) appear only for internal/admin surfaces that
  the gateway deliberately does not route: `/internal/**` with `X-Internal-Requester`,
  `/admin/**` on retention-worker, and actuator health checks.
- **Media bytes never transit the services**: the presigned PUT/GET go straight to
  MinIO at `http://localhost:9000` (the public endpoint configured in Compose).
- Send payloads include one envelope per recipient device *including the sender's
  own device*, because history returns only the caller device's envelope.

## Not covered here (by design)

- **Real deletion by retention** — `MESSAGE_COUNT` requires >100 messages and
  `TIME_BASED` a day-old message; use `scripts/verify-retention-deletion.py`.
- **Presence OFFLINE latency** — derivation runs every 10s with 2-cycle hysteresis;
  use `scripts/verify-heartbeat-latency.py`.
- **Media flow automation beyond HTTP** — `scripts/verify-media-flow.py`.
- **notification-service** — scaffold only, no endpoints yet.
- **WebSocket event delivery** — HTTP files cannot speak WS; `08-realtime.http`
  verifies the handshake contract and documents the live walkthrough.

## Resetting for a clean demo run

```powershell
$env:DOCKER_HOST='npipe:////./pipe/podman-machine-default'
podman compose -f infra/compose/docker-compose.yml down -v
podman compose -f infra/compose/docker-compose.yml up -d
```

`down -v` wipes Postgres/Keycloak/MinIO/Redpanda volumes: seeded users are
re-imported, conversations/messages/media/contacts disappear, and every file
runs green from scratch.
