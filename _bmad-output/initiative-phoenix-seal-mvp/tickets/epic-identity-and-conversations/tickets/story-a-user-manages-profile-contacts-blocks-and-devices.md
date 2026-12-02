---
tracker_id: "14"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/14"
id: 2
type: story
title: "A user manages profile, contacts, blocks, and devices"
parent: epic-identity-and-conversations
after: [1]
refined: false
hitl: false
risk: medium
tracker_status: backlog
---

# A user manages profile, contacts, blocks, and devices

## Description

A signed-in user edits their profile, adds and blocks contacts, and registers or removes devices; removing a device is announced so sessions can be re-established.

## Requirements

Verify: Profile, contact, and block changes persist; a removed device is refused on next use and `device.removed.v1` is emitted once.

- [ ] Profile read and update endpoints exist and persist in `user-db`.
- [ ] Contact list and block list endpoints exist; a blocked user is refused before send.
- [ ] Device register, list, and remove endpoints exist.
- [ ] Device removal emits `device.removed.v1` exactly once.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-identity-and-conversations/epic-identity-and-conversations.md
- architecture — phoenix-seal-gad.md, §8.1, §11.2

## Notes

- Adopted 2026-12-02 from issue #14; the acceptance list is preserved from the original issue.
