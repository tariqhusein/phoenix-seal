---
tracker_id: "19"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/19"
id: 3
type: story
title: "Expired messages are deleted and clients told"
parent: epic-delivery-presence-retention
after: []
refined: false
hitl: false
risk: high
tracker_status: backlog
---

# Expired messages are deleted and clients told

## Description

The retention worker deletes ciphertext past its conversation policy and announces each deletion so clients can purge local copies.

## Requirements

Verify: A conversation set to 24H loses its old ciphertext rows and emits `message.deleted.v1` once; a failed deletion retries without double-emitting; a KEEP_FOREVER conversation is untouched.

- [ ] The worker consumes retention policy updates or caches the policy safely.
- [ ] Expired ciphertext rows are deleted; no plaintext is ever involved.
- [ ] `message.deleted.v1` is emitted once per deleted message.
- [ ] Deletion is idempotent and safe to retry after a crash.
- [ ] The deletion contract is documented for client implementers.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-delivery-presence-retention/epic-delivery-presence-retention.md
- architecture — phoenix-seal-gad.md, §9.3

## Notes

- Adopted 2026-12-02 from issue #19; the acceptance list is preserved from the original issue.
