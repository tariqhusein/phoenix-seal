---
tracker_id: "6"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/6"
id: 4
type: story
title: "API, event, and ADR conventions are written down"
parent: epic-encrypted-walking-skeleton
after: []
refined: true
hitl: true
risk: medium
tracker_status: done
---

# API, event, and ADR conventions are written down

## Description

One accepted ADR fixes the error model, correlation ID, idempotency rule, event contract, and ciphertext envelope shape before five more services invent their own. A person accepts the decision; the document lands with the acceptance.

## Requirements

Verify: The ADR is accepted, and a reviewer can derive the request, response, error, and `message.created.v1` shapes and their status codes from it alone.

1. **A reviewer derives the wire contract from the ADR alone** (epic R5; documents epic R1–R4; ADR-0002 §1–§9)
   **Given** `docs/adr/0002-api-event-and-envelope-conventions.md` at `Accepted`
   **When** a reviewer reads it without the code
   **Then** they can write the request, response, error, and `message.created.v1` shapes and name the status codes for create, replay, conflict, validation failure, and an over-size payload.

2. **Acceptance is recorded, not assumed** (epic R5)
   **Given** the ADR is `Proposed`
   **When** Tarek accepts it
   **Then** Status reads `Accepted` with the acceptance date, and this epic's `companions:` still lists the ADR and its `contract.yaml`.

3. **The storage boundary is closed** (documents epic R1 and R2 under C1; ADR-0002 §2.7)
   **Given** the ADR's may-store / may-never-store table
   **When** a builder adds a column, log field, error field, or event field
   **Then** it falls in a listed row, or the ADR is amended first.

4. **The mirror cannot drift** (documents epic R4; ADR-0002 §10)
   **Given** `contract.yaml` beside the epic design
   **When** the ADR changes
   **Then** both change in the same pull request, and a disagreement is a defect in the YAML.

## Constraints

- ADR-0001's DB-per-service rule binds the decision. D-014 (multi-device) and D-015 (end-to-end content) bind all of it; D-017 binds §2.8 only, because this ADR does not choose the client protocol or its license.
- The ADR fixes the wire contract only: no client crypto implementation, no OpenAPI generation, no schema registry.

## Boundaries

- Must not change: D-014 and D-015, and the base-path, pagination, and single-transaction rules inherited from GAD §8.3, §9.1, §10.
- No code: endpoints, DTOs, migrations, and tests belong to 1.1 and 1.2.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
- architecture — docs/adr/0002-api-event-and-envelope-conventions.md
- architecture — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton.md, Story seam contracts; AD-1–AD-11
- contract — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml
- source — docs/adr/0000-template.md
- source — phoenix-seal-gad.md, §8.2, §9.1, §10, §11

## Notes

- hitl: Tarek accepts the ADR. Criterion 2 is the acceptance step.
- Decision 2026-12-03: Retained as a standalone story. Every other story in this epic cites its output, so folding it into 1.1 would make 1.1 unrefinable and would leave the error and event shapes unwritten until code existed. The "no standalone setup story" guidance is waived by that dependency.
- Decision 2026-12-03: OQ-1 (`signatureScheme = xeddsa`, `ed25519` declared but rejected) and OQ-3 (`registrationId` opaque) are settled inside the ADR, not by a separate decision record.
- R5 is split: this story fixes the contract text; the runtime proof — `application/problem+json` responses with catalog `code`s and one correlation ID on response, log, and event — is written into 1.1 and 1.2 when they are refined.
- Criterion 2 is the only acceptance gate. Nothing is accepted by being written: until it holds, the ADR is `Proposed` and this story is not done.
- Accepted 2026-12-03: Tarek accepted ADR-0002. `docs/adr/0002-api-event-and-envelope-conventions.md` reads `Status: Accepted` with `Accepted: 2026-12-03`, so criterion 2 holds. The story closes when PR #36 merges; issue #6 closes with it.
