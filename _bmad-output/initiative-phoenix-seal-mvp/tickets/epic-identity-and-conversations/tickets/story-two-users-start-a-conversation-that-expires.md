---
tracker_id: "15"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/15"
id: 3
type: story
title: "Two users start a conversation that expires"
parent: epic-identity-and-conversations
after: [2]
refined: false
hitl: false
risk: medium
tracker_status: backlog
---

# Two users start a conversation that expires

## Description

A user opens a 1:1 or group conversation within the 20-participant limit and sets a retention policy that later epics enforce.

## Requirements

Verify: A 1:1 and a 20-person group are created; adding a 21st participant fails with a clear error; a retention change emits `conversation.retention.updated.v1` and reads back.

- [ ] Create, list, and get conversation endpoints exist.
- [ ] The 20-participant limit is enforced in the service, not only the client.
- [ ] Add and remove participant endpoints exist with authorization.
- [ ] A per-conversation retention policy endpoint exists and persists in `conversation-db`.
- [ ] A retention change emits `conversation.retention.updated.v1`.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-identity-and-conversations/epic-identity-and-conversations.md
- architecture — phoenix-seal-gad.md, §8.1, §9.3

## Notes

- Adopted 2026-12-02 from issue #15; the acceptance list is preserved from the original issue.
