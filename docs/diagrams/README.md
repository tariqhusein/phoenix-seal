# PhoenixSeal — Diagrams

This folder holds presentable diagrams for the PhoenixSeal messaging platform (backend-only, REST-first, client-side E2E). The `.mmd` files contain raw Mermaid source (no Markdown code fences) and render in Mermaid-compatible IDE plugins and the Mermaid CLI. To embed one in Markdown (GitHub/GitLab), wrap it in a ```` ```mermaid ```` fenced block.

## Diagrams

| Diagram | File | What it explains |
|---|---|---|
| System Context | `system-context.mmd` | Clients, platform boundary, external infra (Postgres, Redis, Redpanda, Keycloak, MinIO/R2, observability). |
| Container / Service Architecture | `container-services.mmd` | All services, their ports, owning DB, and Kafka event bus edges. |
| Data Ownership (ERD) | `erd-data-ownership.mmd` | Per-service schema: users/devices/contacts/blocks, key store, conversations/memberships, messages/outbox/receipts/retention/sequences, presence heartbeats. |
| API Inventory | `api-inventory.mmd` | Per-service endpoint list with auth requirements (Bearer JWT; sub + dev claims). |
| Send Encrypted Message | `send-encrypted-message.mmd` | Key bundle publication → send transaction (seq + outbox) → history keyset paging → long-poll → outbox relay publishes `message.created.v1`. |
| Key Bundle Publish/Fetch | `key-bundle-publish-fetch.mmd` | Publish signed prekey verified with Bouncy Castle; fetch bundle consuming one-time prekey (FOR UPDATE SKIP LOCKED). |
| Receipts + Derived Status | `receipts-and-status.mmd` | Per-device receipt upsert, derived user status (`READ > DELIVERED > PENDING`), `message.status.v1`. |
| Presence Heartbeat | `presence-heartbeat.mmd` | Heartbeat TTL (default 60s, max 300s) → any-device-online derivation → `user.presence.v1`. |
| Retention Deletion | `retention-deletion.mmd` | Scheduled/manual retention sweep, deletes expired ciphertext, emits `message.deleted.v1` once per message. |
| WebSocket Realtime | `websocket-realtime.mmd` | Authenticated handshake (sub+dev claims, service role rejected), one socket per device, keepalive/idle/token-expiry codes, participant-filtered push, long-poll fallback. |
| WebSocket Push Routing | `websocket-push-routing.mmd` | Which event types (`message.created.v1`, status, deleted, presence, conversation.*) reach which devices; participant/contact filtering rules. |
| Event Contract / Broker Topology | `events-topology.mmd` | All canonical event topics, producers, consumers, partition keys (`conversationId`), at-least-once dedupe by `(consumer, eventId)`, no ciphertext on events. |
| Consistency Model | `consistency-model.mmd` | Strong vs eventual per operation: send+seq+outbox vs receipts/presence/retention/fanout; one-rule summary. |
| Conversation Creation | `conversation-creation.mmd` | Create 1:1 or ≤20-person group, memberships, retention policy, emitted events (`conversation.created.v1`, `conversation.retention.updated.v1`). |
| Media Presigned URL | `media-presigned-url.mmd` | Client-encrypted blob upload/download directly to MinIO/R2; media metadata stored separately; deletion removes blob + metadata. |
| Business Summary | `business-summary.md` | Overview of project scope, capabilities R1‑R5, infra, security model, implementation order, timeline, and next steps. |
| Implementation Timeline | `implementation-timeline.mmd` | Gantt‑style roadmap showing the five epics in build order and deployment‑phase tasks. |

## Sources used

- `phoenix-seal-gad.md` — General Architecture Document (service catalog, key flows, security, deployment)
- `messaging-backend-architecture.md` — Messaging Backend Architecture Design v0.3
- `docs/adr/0002-api-event-and-envelope-conventions.md` — wire contract, idempotency, errors, correlation, events
- `docs/realtime-websocket-contract.md` — WebSocket handshake/auth/push/close codes
- Service DB migrations under `services/*/src/main/resources/db/migration/`
- BMAD planning artifacts under `_bmad-output/initiative-phoenix-seal-mvp/` (initiative, epics, stories, PRDs)

## Notes

- The repo is a Phase 0 scaffold with an increasingly filled implementation: this diagrams folder captures both the intended architecture and the code as it stands.
- `.mmd` files contain raw Mermaid syntax (no Markdown fences) so Mermaid CLI/IDE plugins detect the diagram type. When embedding in Markdown, wrap them in a ```` ```mermaid ```` fenced block.
- `docs/diagrams/` is version-controlled (not gitignored). BMAD render output lives under `_bmad/render/` which is gitignored.
- Diagram sources are not rendered as images in this repo; paste any `.mmd` file into GitHub/GitLab or use a Mermaid live editor to view them.
