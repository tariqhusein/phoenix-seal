---
tracker_id: "9"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/9"
id: 1
type: story
title: "Send and read an encrypted message end-to-end"
parent: epic-encrypted-walking-skeleton
after: [4]
refined: false
hitl: false
risk: high
tracker_status: backlog
---

# Send and read an encrypted message end-to-end

## Description

A dev-seeded device publishes public key bundles, sends ciphertext envelopes through the gateway, and reads history in order with safe retries. The gateway route, Key Service, and Message Service are proven as one flow rather than as separate layers.

## Requirements

Verify: Two simulated devices on the local stack exchange a message; a repeated `clientMessageId` returns the same message and `seq`; a different body under it returns `409`; history pages by `beforeSeq` and long-polls by `afterSeq`; the smoke run records send p95 against B-1.

- [ ] Device identity public key, signed prekey, and one-time prekeys are stored in `key-db`; only public material is accepted.
- [ ] `GET /users/{userId}/keys` returns every device's public bundle, consumes at most one one-time prekey per device, and returns an empty device list for an unknown user.
- [ ] Signed prekey signatures are verified with Bouncy Castle, including the known-answer rejection vectors; no libsignal native code runs on the server.
- [ ] `POST /messages` accepts ciphertext envelopes plus `clientMessageId`, idempotent by `(senderDeviceId, clientMessageId)`; a different body under the same key is `409 idempotency-conflict`.
- [ ] The message row and its outbox row are written in one transaction with the allocated `seq`.
- [ ] `seq` is monotonic per conversation; history pages by `beforeSeq`; long-poll waits on `afterSeq`; every page is ascending and carries only the caller device's envelope.
- [ ] The gateway routes to Key and Message services, propagates the correlation ID, and exposes health.
- [ ] Every error is `application/problem+json` with a catalog `code`, and the `correlationId` equals both `X-Correlation-ID` and the value in the logs and event.
- [ ] No plaintext or private key is accepted, stored, or logged anywhere in the flow.
- [ ] Each service opens only its own database; no cross-service datasource or query is introduced (ADR-0001, AD-9).

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
- architecture — docs/adr/0002-api-event-and-envelope-conventions.md, §2–§4, §6, §7
- architecture — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton.md, Story seam contracts; AD-1–AD-11
- contract — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml

## Notes

- Adopted 2026-12-02 from issue #9; the acceptance list is preserved from the original issue and absorbs #8 and #11.
- Waits on the conventions ADR (story 1.4, issue #6): the envelope, error model, and idempotency key are fixed there before these endpoints are coded.
- When refined, every criterion cites the ADR section it implements, and no shape is restated with a difference.
- Owns the send half of R6: the compose smoke run records send p95 against B-1 in the epic's Notes.
