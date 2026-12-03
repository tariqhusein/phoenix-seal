---
tracker_id: "4"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/4"
id: 3
type: story
title: "The repository enforces its own baseline"
parent: epic-encrypted-walking-skeleton
after: []
refined: true
hitl: true
risk: low
tracker_status: backlog
---

# The repository enforces its own baseline

## Description

Main is protected, the repository carries the Apache-2.0 license, and CI is the check that gates every merge. A person configures the GitHub settings; the editor baseline and issue templates land with the same change.

## Requirements

Verify: A direct push to `main` is rejected; a pull request without the `build` check cannot merge; `LICENSE` holds Apache-2.0 and `.editorconfig` is present.

1. **A direct push to `main` is rejected** (epic R7)
   **Given** `main` protection with admins enforced
   **When** anyone pushes a commit directly to `main`
   **Then** GitHub rejects it, and the protection API shows a pull request is required.

2. **A pull request without the build check cannot merge** (epic R7)
   **Given** an open pull request whose `build` check has not passed
   **When** merge is attempted
   **Then** GitHub blocks it. The required context is `build`; being up to date with `main` is not required.

3. **The license and editor baseline are settled** (epic R7)
   **Given** a fresh clone
   **When** the repository root is listed
   **Then** `LICENSE` holds the full text of Apache-2.0, `README.md`'s `## License` section states Apache-2.0 and links it, and `.editorconfig` exists.

4. **CODEOWNERS routes review where it can** (epic R7)
   **Given** `.github/CODEOWNERS` and the protection settings
   **When** a pull request is opened by someone other than the owner
   **Then** the owner is requested for review. On the owner's own pull request no review request appears, because GitHub never requests a review from the author; `require_code_owner_reviews` stays false.

5. **Templates exist where they are needed** (epic R7)
   **Given** the repository
   **When** a new issue is opened
   **Then** at least a bug template and a task template are offered. The ADR template already exists at `docs/adr/0000-template.md`.

## Constraints

- The license choice is a legal decision for the repository owner, not a builder's default.

## Boundaries

- Must not change: D-021 (PR-only `main`), the required check name `build`, and the current zero-approval setting that lets a solo owner merge.
- Deferred: `packages: write` for GHCR belongs to the epic that first publishes images; no image is built today (D-008).

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
- architecture — phoenix-seal-gad.md, §12.1, §12.3, D-020, D-021
- source — java-microservices-setup.md, §1
- source — README.md, `## License`

## Notes

- hitl: the GitHub branch-protection and repository settings need a person, and the license needs an owner's decision.
- Decision 2026-12-03: Repository license is **Apache-2.0**. Chosen for the Java ecosystem fit, the explicit patent grant, and permissive reuse; the client's `libsignal` AGPL question stays separate (Q-009, story 5.2 / #25). `LICENSE` and the README's `## License` section landed with this decision, so criterion 3 now needs only `.editorconfig`.
- Assumption: no source names `.editorconfig`; the editor baseline is adopted as an engineering baseline (UTF-8, LF, four-space Java indent) and the owner may waive it.
- Decision 2026-12-03: Kept as its own story rather than folded into the send/read journey, because its steps are repository settings and a legal choice rather than code; the owner approved that split on 2026-12-03.
- Verified 2026-12-03: `main` already requires a pull request, enforces the rule for admins, requires the `build` check with `strict=false`, and requires zero approvals; `.github/CODEOWNERS` (`* @tariqhusein`) exists. Criteria 1 and 2 therefore hold before any change, and criterion 4 holds as configuration but is not observable as a review request on the owner's own pull requests. Criterion 3 is down to `.editorconfig`; criterion 5 remains, because `.github/ISSUE_TEMPLATE/` does not exist.
