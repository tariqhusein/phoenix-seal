---
tracker_id: "43"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/43"
id: 5
type: story
title: "Investigate Testcontainers for relay integration tests"
parent: epic-encrypted-walking-skeleton
after: []
refined: true
hitl: false
risk: low
tracker_status: backlog
state: backlog
---

# Investigate Testcontainers for relay integration tests

## Description

Previous attempts to use Testcontainers for integration tests produced no result — no Testcontainers BOM or container exists across `services/*/src/test`. Story 1.2's outbox relay integration tests were written using the existing Podman CLI pattern (`podman run postgres:16-alpine` via `@DynamicPropertySource`), which works around Windows/Podman constraints that prevent Testcontainers' Ryuk reaper from surfacing logs. This technical-debt ticket parks the Testcontainers switch-over to revisit when support stabilizes.

## Requirements

1. **Add Testcontainers BOM to dependency management** (technical debt)
   **Given** root `pom.xml` without a Testcontainers BOM
   **When** the BOM is added
   **Then** Testcontainers versions are managed consistently across modules; no explicit version pins needed in module POMs

2. **Migrate MessageServiceIntegrationTest from Podman CLI to Testcontainers** (technical debt)
   **Given** `MessageServiceIntegrationTest` shells out to `podman run postgres:16-alpine` via `@DynamicPropertySource`
   **When** migrated to Testcontainers `@Container` Postgres
   **Then** the test starts/stops Postgres via Testcontainers lifecycle, wires datasource via `@DynamicPropertySource`, and no longer depends on the `podman` CLI being on PATH

3. **Verify relay integration tests pass under Testcontainers** (technical debt)
   **Given** outbox relay integration tests written for story 1.2
   **When** run under Testcontainers Postgres
   **Then** happy publish, crash-before-ack dedupe, stop-on-failure, and broker-down-does-not-fail-send tests all pass

4. **Document the decision** (technical debt)
   **Given** both patterns have been evaluated
   **When** the investigation concludes
   **Then** a dated `Decision:` line is recorded in this ticket's Notes stating whether to keep the Podman CLI pattern or switch to Testcontainers, with the reason

## Constraints

None beyond the project's general constraints. This is a testing-infrastructure change, not a product change.

## Boundaries

- Must not change: story 1.2's relay implementation, the Podman CLI pattern's current behavior, or any production code.
- Not here: no changes to `./mvnw test` behavior locally (Testcontainers tests are excluded or run only when a container runtime is available, per AD-10); no CI changes unless the user requests them.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
- architecture — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton.md, AD-10 (verification: Testcontainers tests required, not skippable)
- parent plan — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/tickets/story-message-creation-reaches-the-broker-through-the-outbox-plan.md (story 1.2)

## Notes

- **Technical debt:** this ticket is not part of issue #10's feature scope; it is a standalone maintenance item tracked as GitHub issue #43.
- Assumption: Testcontainers' Ryuk reaper cannot surface logs under Podman on Windows (the reason `MessageServiceIntegrationTest` uses `podman run` directly). Revisit when this is resolved.
- Decision: pending — keep Podman CLI pattern (current) or switch to Testcontainers. Record the choice here when made.
- Risk: low — this is test infrastructure only; no production behavior changes.
