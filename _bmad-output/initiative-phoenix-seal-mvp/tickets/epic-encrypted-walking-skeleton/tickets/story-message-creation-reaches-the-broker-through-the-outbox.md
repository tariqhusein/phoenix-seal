---
tracker_id: "10"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/10"
id: 2
type: story
title: "Message creation reaches the broker through the outbox"
parent: epic-encrypted-walking-skeleton
after: [1]
refined: false
hitl: false
risk: medium
tracker_status: backlog
---

# Message creation reaches the broker through the outbox

## Description

A committed message produces exactly one `message.created.v1` event, even across relay restarts, because the message row and the outbox row commit together.

## Requirements

Verify: Stop the relay mid-publish, restart it, and the topic holds one event per message with no duplicates after consumer dedupe.

- [ ] The message row and its outbox row are written in one database transaction.
- [ ] The relay publishes `message.created.v1` and marks published rows idempotently.
- [ ] A relay crash between publish and mark does not duplicate the event after consumer dedupe.
- [ ] Failure and retry behavior is documented and covered by a test.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md

## Notes

- Adopted 2026-12-02 from issue #10; the acceptance list is preserved from the original issue.
