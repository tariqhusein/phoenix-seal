---
tracker_id: "4"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/4"
id: 3
type: story
title: "The repository enforces its own baseline"
parent: epic-encrypted-walking-skeleton
after: []
refined: false
hitl: true
risk: low
tracker_status: backlog
---

# The repository enforces its own baseline

## Description

Main is protected, the licence and editor baseline exist, and CI is the check that gates every merge. A person configures the GitHub settings; the files land with the change.

## Requirements

Verify: A direct push to `main` is rejected; a pull request without the CI check cannot merge; `LICENSE` and `.editorconfig` are present.

- [ ] `main` requires a pull request, the CI status check, and dismisses stale approvals.
- [ ] Dependabot covers Maven and GitHub Actions (already present) and CODEOWNERS routes review.
- [ ] `LICENSE` and `.editorconfig` exist and match the project's conventions.
- [ ] Actions permissions allow GHCR `packages: write` where images are published.
- [ ] Issue and ADR templates exist where they are needed.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
- source — java-microservices-setup.md, §1–§2

## Notes

- Adopted 2026-12-02 from issue #4; the acceptance list is preserved from the original issue.
- hitl: the GitHub branch-protection and repository settings need a person; the file changes ship with the same change.
