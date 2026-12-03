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

Verify: Stop the relay mid-publish, restart it, and the topic holds one event per message with no duplicates after consumer dedupe; the event carries no ciphertext or `keyMetadata`; the smoke run records publish p95 against B-5.

- [ ] The relay publishes `message.created.v1` from the row that story 1.1 writes in the send transaction.
- [ ] The envelope carries `eventId`, `type`, `version`, `occurredAt`, `producer`, `correlationId`, `conversationId`, and a `payload` of identifiers only.
- [ ] The relay marks published rows idempotently; a crash between publish and mark does not duplicate the event after consumer dedupe.
- [ ] Failure and retry behaviour is documented and covered by a test: the relay stops at the first failure and never skips ahead.
- [ ] The event contains no ciphertext and no `keyMetadata`.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
- architecture — docs/adr/0002-api-event-and-envelope-conventions.md, §8
- architecture — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton.md, Story seam contracts; AD-6
- contract — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml

## Notes

- Adopted 2026-12-02 from issue #10; the acceptance list is preserved from the original issue.
- Story 1.1 lands the outbox row inside the send transaction; this story adds the relay, topic creation, retry, and the duplicate-suppression proof.
- When refined, every criterion cites the ADR section it implements.
- Owns the publish half of R6: the compose smoke run records publish p95 against B-5 in the epic's Notes.
