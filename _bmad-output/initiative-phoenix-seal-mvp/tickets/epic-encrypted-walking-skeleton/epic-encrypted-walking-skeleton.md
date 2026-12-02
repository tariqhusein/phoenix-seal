---
tracker_id: "7"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/7"
type: epic
title: "Encrypted walking skeleton"
parent: initiative-phoenix-seal-mvp
covers: ["R1"]
sources: ["phoenix-seal-gad.md", "messaging-backend-architecture.md", "docs/adr/0001-initial-architecture.md"]
companions: []
after: []
refined: false
risk: high
---

# Encrypted walking skeleton

## Description

The riskiest path first: a device publishes public key material, sends a ciphertext envelope through the gateway, and history comes back in order. Local infrastructure, CI, routing, idempotency, and the outbox are proven here, so every later epic builds on a flow that already works end to end.

## Outcome

A developer runs the local stack and moves ciphertext between two simulated devices with correct ordering, safe retries, and an event on the broker.

## Done when

- `./mvnw test` contains real tests for key publish/fetch, send idempotency, sequence ordering, and outbox publication.
- Two simulated devices exchange a message through the gateway against the compose stack.
- A duplicate `clientMessageId` returns the original message and `seq`; the outbox publishes `message.created.v1` exactly once.
- The error model, correlation ID, idempotency header, and ciphertext envelope shape are recorded in an accepted ADR.

## Boundaries

- Belongs to epic-identity-and-conversations: real Keycloak identity; this epic stubs JWT validation only.
- Belongs to epic-delivery-presence-retention: receipts and presence.
- No Kubernetes deployment here; local compose only.
- Non-goal: group fanout and retention policy.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/initiative-phoenix-seal-mvp.md, Requirements R1
- architecture — phoenix-seal-gad.md, §9.1, §10, §12.1
- architecture — messaging-backend-architecture.md, §4–§5, §11
- source — java-microservices-setup.md, §1–§2

## Notes

- refined: false — scope agreed; requirements land when the epic is refined.
- Decision 2026-12-02: Folds the former Phase 0 foundations (monorepo, CI, compose) into this epic instead of keeping a setup epic; finished foundation issues are closed, the rest are adopted below.
- Decision 2026-12-02: Gateway routing, Key Service, and Message Service ship as one journey story so the skeleton is verified end to end, not as horizontal layers.
- Decision 2026-12-02: Build order is conventions ADR (1.4), repository baseline (1.3), send/read (1.1), outbox (1.2). Send/read now waits on the conventions entry because the envelope, error model, and idempotency header must be fixed before the endpoints are coded; the repository baseline stays parallel since it gates merges, not code.
