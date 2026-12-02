---
tracker_id: "18"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/18"
id: 2
type: story
title: "Presence reflects device heartbeats"
parent: epic-delivery-presence-retention
after: []
refined: false
hitl: false
risk: medium
tracker_status: backlog
---

# Presence reflects device heartbeats

## Description

A device heartbeat keeps its user online and TTL expiry takes them offline, with only the derived user presence exposed to other users.

## Requirements

Verify: A heartbeat makes the user online; stopping heartbeats flips them offline after the TTL; a second device keeps the user online; no per-device detail is returned to other users.

- [ ] A device heartbeat path updates presence on every authenticated call or an explicit ping.
- [ ] Device presence is stored in Redis with a TTL.
- [ ] User presence is online when any device is online.
- [ ] A presence query endpoint returns only derived user presence.
- [ ] `user.presence.v1` is emitted where downstream consumers need the change.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-delivery-presence-retention/epic-delivery-presence-retention.md
- architecture — phoenix-seal-gad.md, §8.3, D-019

## Notes

- Adopted 2026-12-02 from issue #18; the acceptance list is preserved from the original issue.
