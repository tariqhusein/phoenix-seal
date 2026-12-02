---
tracker_id: "17"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/17"
id: 1
type: story
title: "Recipients get per-device receipts and derived status"
parent: epic-delivery-presence-retention
after: ["epic-identity-and-conversations"]
refined: false
hitl: false
risk: medium
tracker_status: backlog
---

# Recipients get per-device receipts and derived status

## Description

Each device receipt is recorded idempotently and the user-level status follows the furthest device, so the sender sees one trustworthy status per recipient.

## Requirements

Verify: Deliver and read from two devices for one user; the user status reaches READ once; replaying the same receipt changes nothing and `message.status.v1` is emitted once per transition.

- [ ] `message.created.v1` creates a PENDING receipt per recipient device.
- [ ] Devices can post DELIVERED and READ receipts for their own device only.
- [ ] User status is derived as `max(device statuses)` with READ > DELIVERED > PENDING.
- [ ] `message.status.v1` is emitted on each transition, exactly once.
- [ ] Consumers are idempotent across redelivery and restart.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-delivery-presence-retention/epic-delivery-presence-retention.md
- architecture — phoenix-seal-gad.md, §9.2

## Notes

- Adopted 2026-12-02 from issue #17; the acceptance list is preserved from the original issue.
