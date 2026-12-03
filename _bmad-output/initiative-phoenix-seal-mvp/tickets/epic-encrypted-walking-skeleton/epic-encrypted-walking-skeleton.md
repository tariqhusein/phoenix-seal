---
tracker_id: "7"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/7"
type: epic
title: "Encrypted walking skeleton"
parent: initiative-phoenix-seal-mvp
covers: ["R1"]
sources: ["phoenix-seal-gad.md", "messaging-backend-architecture.md", "docs/adr/0001-initial-architecture.md", "java-microservices-setup.md"]
companions: ["docs/adr/0002-api-event-and-envelope-conventions.md", "_bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton.md", "_bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml"]
after: []
refined: false
risk: high
---

# Encrypted walking skeleton

## Description

The riskiest path first: a device publishes public key material, sends a ciphertext envelope through the gateway, and history comes back in order. Local infrastructure, CI, routing, idempotency, and the outbox are proven here, so every later epic builds on a flow that already works end to end.

## Outcome

A developer runs the local stack and moves ciphertext between two simulated devices with correct ordering, safe retries, and an event on the broker.

## Requirements

- R1 (parent R1; ADR-0002 §2.8, §2.9): A device publishes public key material and any authenticated device fetches a bundle; only public material is stored, and a signed-prekey signature is verified with Bouncy Castle before the bundle is accepted.
- R2 (parent R1; ADR-0002 §2.1–§2.7, §3, §4): A sender posts ciphertext envelopes under a `clientMessageId`; one transaction allocates a per-conversation `seq` and writes the message and its outbox row; a replay returns the original `messageId` and `seq`, and a different body under the same key is a conflict.
- R3 (parent R1; ADR-0002 §5): A recipient device pages history by `beforeSeq` and long-polls by `afterSeq`; every page is ascending by `seq` and carries only the caller device's envelope.
- R4 (parent R1; ADR-0002 §8): Every accepted message yields exactly one `message.created.v1` in effect; publication goes through the transactional outbox, and the event carries identifiers, never ciphertext.
- R5 (parent R1; ADR-0002 §6, §7): Every gateway and service error is RFC 7807 with a stable `code`, and one correlation ID ties the request, response, log lines, and event together.
- R6 (parent R1; arch-epic B-1, B-5): The compose smoke run measures send p95 (story 1.1) and publish p95 (story 1.2) against the provisional budgets and records the observed values in this epic's Notes.
- R7 (source — `java-microservices-setup.md` §1, `phoenix-seal-gad.md` §12.3, D-020, D-021): A change reaches `main` only through a pull request that passes CI, in a public repository that has a licence decision and an editor baseline recorded.

## Constraints

- C1 (INV-1; D-015): No plaintext, private key, session key, or ciphertext fragment in a row, log line, metric label, error body, event, or trace attribute.
- C2 (INV-2; ADR-0001): Each database has exactly one owning service; no service reads another's tables.
- C3 (D-017; D-016, Q-009): The server runs no libsignal code; Bouncy Castle verifies signatures only. The AGPL acceptance for the client library stays open.
- C4 (epic boundary): Local compose only. No Kubernetes, service mesh, or managed cloud dependency.
- C5 (AD-8): Real identity, membership, receipts, presence, retention, and group fanout are stubs here or belong to sibling epics.

## Done when

- `./mvnw test` contains real tests for key publish/fetch, send idempotency, sequence ordering, and outbox publication.
- Two simulated devices exchange a message through the gateway against the compose stack.
- A duplicate `clientMessageId` returns the original message and `seq`; the outbox publishes `message.created.v1` exactly once.
- The error model, correlation ID, idempotency key (`clientMessageId`, with `Idempotency-Key` required to match when sent), and ciphertext envelope shape are recorded in an accepted ADR.
- The compose smoke run records send p95 and publish p95 against B-1 and B-5 in this epic's Notes.

## Boundaries

- Belongs to epic-identity-and-conversations: real Keycloak identity; this epic stubs JWT validation only.
- Belongs to epic-delivery-presence-retention: receipts and presence.
- No Kubernetes deployment here; local compose only.
- Non-goal: group fanout and retention policy.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/initiative-phoenix-seal-mvp.md, Requirements R1
- architecture — phoenix-seal-gad.md, §8.2, §8.3, §9.1, §10, §11, §12.1, §12.3
- architecture — docs/adr/0002-api-event-and-envelope-conventions.md
- architecture — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton.md
- contract — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml
- source — docs/adr/0001-initial-architecture.md
- source — java-microservices-setup.md, §1
- source — messaging-backend-architecture.md, §4–§5, §11

## Notes

- Decision 2026-12-03: Adopted the `arch-epic` design as this epic's architecture companion; R1–R6 derive from it. R7 derives from `java-microservices-setup.md` §1 and D-020/D-021, because the companion contains no repository-baseline design.
- Decision 2026-12-03: Story order is conventions ADR (1.4), repository baseline (1.3), send/read (1.1), outbox (1.2). Send/read waits on the conventions entry because the envelope, error model, and idempotency key must be fixed before the endpoints are coded; the repository baseline stays parallel since it gates merges, not code.
- Decision 2026-12-03: R6 is split between the two code stories: 1.1 records send p95 against B-1, 1.2 records publish p95 against B-5, and the observed values are written into this epic's Notes at the smoke run. Tarek confirms them at acceptance; they are not a CI gate.
- Decision 2026-12-03: The outbox story (1.2) waits on send/read (1.1) because 1.1's send transaction writes the outbox row; 1.2 adds the relay, topic creation, retry, and the duplicate-suppression proof.
- Decision 2026-12-03: Tarek accepted ADR-0002 on 2026-12-03. The GAD §8.2 `request_hash` field and the §10 `clientMessageId` precedence rule are part of the accepted contract, so stories 1.1 and 1.2 implement them as written.
- Assumption: no source names `.editorconfig`; the editor baseline is adopted as an engineering baseline (UTF-8, LF, four-space Java indent) and the owner may waive it.
