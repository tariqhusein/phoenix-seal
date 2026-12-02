---
tracker_id: "6"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/6"
id: 4
type: story
title: "API, event, and ADR conventions are written down"
parent: epic-encrypted-walking-skeleton
after: []
refined: false
hitl: true
risk: medium
tracker_status: backlog
---

# API, event, and ADR conventions are written down

## Description

One accepted ADR fixes the error model, correlation ID, idempotency header, event naming, and ciphertext envelope shape before five more services invent their own.

## Requirements

Verify: The ADR is accepted; a reviewer can derive request and event shapes from it alone, and later tickets reference it.

- [ ] The ADR template in `docs/adr` is used for the decision.
- [ ] Event naming and versioning convention (`<entity>.<action>.v1`) is stated with an example.
- [ ] The error model is RFC 7807 Problem Details, with the fields and media type named.
- [ ] Correlation ID header, propagation rule, and idempotency header are defined.
- [ ] The ciphertext envelope contract is written down, including what the server may and may not store.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
- architecture — phoenix-seal-gad.md, §10
- source — docs/adr/0000-template.md

## Notes

- Adopted 2026-12-02 from issue #6; the acceptance list is preserved from the original issue.
- hitl: the decision needs a person to accept the ADR.
