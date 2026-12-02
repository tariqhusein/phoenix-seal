---
tracker_id: ""
remote: ""
type: initiative
title: "PhoenixSeal MVP"
covers: []
sources: ["phoenix-seal-gad.md", "messaging-backend-architecture.md", "java-microservices-setup.md", "docs/adr/0001-initial-architecture.md"]
companions: []
after: []
risk: high
---

# PhoenixSeal MVP

## Description

Deliver the first operable PhoenixSeal release: a backend-only, REST-first messaging platform where clients encrypt end to end, the server stores ciphertext and public key material only, and each capability in the GAD's phased plan ships as one verified increment. This initiative owns the five capability epics that replace the phase-per-epic backlog.

## Requirements

- R1 (`phoenix-seal-gad.md` §2.2, §9.1): A registered device publishes public key bundles and sends a ciphertext envelope that another device reads back with correct ordering, idempotency, and event publication.
- R2 (`phoenix-seal-gad.md` §8.1, §9.3): A user signs in through Keycloak, manages profile, contacts, blocks, and devices, and holds 1:1 or ≤20-participant conversations with a configurable retention policy.
- R3 (`phoenix-seal-gad.md` §8.3, §9.2, §9.3): Recipients produce per-device receipts with a derived user status, presence reflects device heartbeats, and expired ciphertext is deleted with a deletion event.
- R4 (`phoenix-seal-gad.md` §7.1, §2.3): Connected devices receive messages without polling, and media moves as client-encrypted blobs through presigned URLs.
- R5 (`phoenix-seal-gad.md` §11.3, §12.2, §13): The system is observable, hardened, license-compliant, and deployable to the OCI Always Free k3s target.

## Constraints

- Client-side E2E (D-015): the server never accepts or stores plaintext or private keys.
- Group size ≤20 (D-012); database per service, no cross-service reads (ADR-0001).
- Free/low-cost footprint: 2 OCPU / 12 GB ARM VM (`phoenix-seal-gad.md` §4).
- libsignal stays client-side; server verification uses Bouncy Castle (D-017); AGPL acceptance is still open.

## Done when

- A device on the local stack publishes keys, sends ciphertext, and another device reads it back by `seq`; a duplicate `clientMessageId` returns the original message.
- Authenticated users create a 1:1 and a 20-person group; the 21st participant is refused; a retention change is readable back.
- Receipts, presence, and retention behave as specified across restarts; deletions emit `message.deleted.v1`.
- A connected device receives a new message over WebSocket/SSE and can upload/download an encrypted blob.
- The MVP runs on the OCI k3s target with health, metrics, and logs, and the AGPL decision is recorded.

## Boundaries

- Non-goal: any UI; the REST/event contracts are the product surface.
- Non-goal: content search (incompatible with E2E), rich message types, and E2E backup/recovery in this release.
- Non-goal: multi-region scale and distributed transactions (`phoenix-seal-gad.md` §2.4).
- Touch point: Keycloak — identity provider; owner: epic-identity-and-conversations.
- Touch point: Postgres, Redis, Redpanda, MinIO — local and cloud infrastructure; owners: epic-encrypted-walking-skeleton (local), epic-production-hardening (cloud).
- Tracer path: key bundle → ciphertext send → receipt/presence → retention delete → realtime push → deployed MVP.

## References

- architecture — phoenix-seal-gad.md, §2–§15
- architecture — messaging-backend-architecture.md, §11–§14
- architecture — docs/adr/0001-initial-architecture.md
- source — java-microservices-setup.md, §1–§6

## Notes

- Decision 2026-12-02: The GAD's six "Phase N" workstreams are delivered as five capability epics; the Phase 0 foundation work folds into the walking skeleton instead of standing alone as an epic.
- Decision 2026-12-02: The backlog is tracked as GitHub issues under one initiative milestone and on Project #2; the `phase:*` labels remain as rollout markers.
- Assumption: GitHub Issues and Project #2 are the system of record for ticket state; `_bmad-output/` holds the requirements and verification contracts.
- Open question: which client platform validates libsignal first (GAD Q-005) — needed before any client work starts, not for this backlog.
