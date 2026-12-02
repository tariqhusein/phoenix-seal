---
tracker_id: "21"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/21"
id: 1
type: story
title: "Connected devices receive messages without polling"
parent: epic-realtime-and-media
after: ["epic-delivery-presence-retention"]
refined: false
hitl: false
risk: high
tracker_status: backlog
---

# Connected devices receive messages without polling

## Description

An authenticated device opens a WebSocket or SSE connection and receives its message events as they happen, while long-poll stays available as the documented fallback.

## Requirements

Verify: Two connected devices receive a new message push within a second; a disconnected device falls back to long-poll and gets the same message; an unauthenticated connection is refused.

- [ ] The gateway accepts authenticated WebSocket or SSE connections and rejects anonymous ones.
- [ ] Connections subscribe to the events relevant to their own devices and receive them promptly.
- [ ] Long-poll remains supported and returns the same data.
- [ ] Connection, authentication, and rate-limit behavior is documented.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-realtime-and-media/epic-realtime-and-media.md
- architecture — phoenix-seal-gad.md, §2.3, §7.1

## Notes

- Adopted 2026-12-02 from issue #21; the acceptance list is preserved from the original issue.
