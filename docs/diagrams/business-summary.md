# PhoenixSeal — Business Summary

**Project:** PhoenixSeal (backend-only, REST-first instant-messaging platform)  
**Stack:** Java 21 · Spring Boot 4.2 · Spring Cloud 2026.0.0 · Maven monorepo · groupId `io.phoenixseal` · base package `io.phoenixseal.<service>`  
**Scope:** Backend services only; client-side E2E uses ciphertext envelopes + public key material only — **never** plaintext or private keys.

---

## 1. What it does (core capabilities)

| Epic | Requirement (R1–R5) | Done when |
|------|----------------------|-----------|
| **epic-encrypted-walking-skeleton** (R1) | Device publishes public key bundles, sends ciphertext envelope through the gateway, another device reads back messages in order; duplicate `clientMessageId` returns original. | A simulated device can publish keys, send a message, and a peer can page history with idempotent replay. |
| **epic-identity-and-conversations** (R2) | Sign‑in via Keycloak, manage profiles/contacts/blocks/devices, start 1:1 or ≤20‑person conversation with configurable retention. | Users sign in, add contacts, create 1:1 and group chats (up to 20 participants), set retention policies. |
| **epic-delivery-presence-retention** (R3) | Per‑device receipts, derived user status (`READ > DELIVERED > PENDING`), presence from device heartbeats, scheduled deletion of expired ciphertext emitting `message.deleted.v1`. | Sender sees delivery/read status; presence follows device TTL with hysteresis; retention worker removes expired ciphertext once per message. |
| **epic-realtime-and-media** (R4) | Connected devices receive messages without polling, realtime push over WebSocket, media uploaded as client‑encrypted blobs via short‑lived presigned URLs (≤10 MB). | Authenticated WebSocket connection, participant‑filtered push, long‑poll fallback, upload/download encrypted media directly to object storage. |
| **epic-production-hardening** (R5) | Observable (Prometheus/Grafana/Loki), CI/CD pipeline, security baseline (Bouncy Castle XEdDSA verification, no private keys stored), deployable to OCI Always‑Free k3s. | Health checks, metrics, logs, automated tests, security review, k3s deployment manifest, AGPL decision recorded. |

---

## 2. Infrastructure (local vs target)

### Local dev stack (docker‑compose)
- PostgreSQL 16 (multi‑DB per service, port 5432)
- Redis 7 (presence/cache, port 6379)
- Redpanda Kafka (port 9092, proxy 8082, admin 9644)
- Keycloak 26.2 (realm `phoenixseal`, port 8088→8080)
- MinIO / R2 (object storage, ports 9000/9001)
- API Gateway Spring Cloud on port 8080

### Target (OCI k3s, Always Free ARM)
- Single‑node k3s cluster
- Each service runs in its own pod, owns its Postgres DB
- Shared Redpanda topics for events
- Keycloak as external identity provider
- MinIO/R2 for encrypted media blobs

---

## 3. Security model

- **Never store plaintext or private keys.** The server keeps only:
  - `identity_key` (32 bytes, public)
  - `signed_prekey.publicKey` + signature (Ed25519, Bouncy Castle)
  - One‑time prekey public keys (capped at 200 unused per device)
- All key operations go through `XEdDSA` verification; unknown fields are rejected.
- Clients encrypt blobs locally and upload ciphertext via presigned URLs; the server never sees plaintext.

---

## 4. Implementation order (epic sequence)

```
epic-encrypted-walking-skeleton   →   R1   (key bundle → send → history)
epic-identity-and-conversations   →   R2   (Keycloak users, conversations, retention)
epic-delivery-presence-retention →   R3   (receipts, derived status, heartbeat TTL, retention delete)
epic-realtime-and-media           →   R4   (WebSocket push, presigned media uploads/downloads)
epic-production-hardening         →   R5   (observability, CI/CD, security baseline, k3s deploy)
```

Each step builds on the previous: R1 proves the core flow; R2 adds identities; R3 adds delivery/presence/retention; R4 closes the polling gap and brings media; R5 polishes production readiness.

---

## 5. Timeline (high‑level Gantt view)

```mermaid
gantt
    title PhoenixSeal MVP Roadmap
    dateFormat  YYYY-MM-DD
    section Epics
    R1 Walking Skeleton      :a1, 2026-01-01, 14d
    R2 Identity & Conversations :a2, after R1, 14d
    R3 Delivery, Presence, Retention :a3, after R2, 14d
    R4 Realtime & Media       :a4, after R3, 14d
    R5 Hardening              :a5, after R4, 14d
    section Deployment
    k3s Deploy                :b1, 2026-02-01, 7d
    CI/CD Pipeline            :b2, after b1, 7d
```

*(Render this diagram in any Mermaid viewer.)*

---

## 6. Next concrete actions

1. **Smoke test R1** – run the story *Send and read an encrypted message end-to-end* (two simulated devices, same `clientMessageId`). Verify ordering and idempotency.
2. **Confirm first epic** with the squad (walking‑skeleton acceptance criteria).
3. **Start BMad setup** if not done yet:  
   ```bash
   uv run "C:\Users\tariq\Documents\phoenix-seal\.agents\skills\bmad\scripts\startup_check.py" --project-root C:\Users\tariq\Documents\phoenix-seal --skill bmad-agent-architect
   ```
4. Add `docs/diagrams/business-summary.md` to your slide deck and link the live Mermaid diagrams (open `.mmd` in <https://mermaid.live> or GitHub/GitLab).

---

*The BMad Agent is ready to help with next steps — tutorial, migration, initiative management, or any other module.* Just tell me what you'd like to do!
