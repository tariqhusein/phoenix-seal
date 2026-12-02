---
tracker_id: "25"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/25"
id: 2
type: story
title: "Security and AGPL compliance are reviewed"
parent: epic-production-hardening
after: []
refined: false
hitl: true
risk: high
tracker_status: backlog
---

# Security and AGPL compliance are reviewed

## Description

The threat model, rate limits, scanning, and the libsignal licence position are settled in writing before any client is distributed.

## Requirements

Verify: An accepted ADR records the AGPL decision; rate limits are enforced on auth, key, and send routes; CI runs secret, dependency, and image scanning; no plaintext or private key appears in logs or storage.

- [ ] An accepted ADR states the AGPL-3.0 position for `libsignal-client` and what distribution is allowed.
- [ ] Rate limits cover auth, key fetch, send, and polling endpoints.
- [ ] Secret scanning, dependency scanning, and image scanning run in CI.
- [ ] Threat-model notes cover metadata leakage, device removal, and key rotation.
- [ ] No plaintext or private key is present in logs, storage, or events.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-production-hardening/epic-production-hardening.md
- architecture — phoenix-seal-gad.md, §11.3, §14
- source — phoenix-seal-gad.md, Q-009

## Notes

- Adopted 2026-12-02 from issue #25; the acceptance list is preserved from the original issue.
- Open question: AGPL acceptance for `libsignal-client` — this story is where it is closed.
