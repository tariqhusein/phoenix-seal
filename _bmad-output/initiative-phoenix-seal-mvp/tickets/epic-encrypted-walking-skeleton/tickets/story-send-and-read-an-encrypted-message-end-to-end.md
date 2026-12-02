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

A registered device publishes public key bundles, sends ciphertext envelopes through the gateway, and reads history in order with safe retries. The gateway route, Key Service, and Message Service are proven as one flow rather than as separate layers.

## Requirements

Verify: Two simulated devices on the local stack exchange a message; a repeated `clientMessageId` returns the same message and `seq`; history pages by `beforeSeq` and long-polls by `afterSeq`.

- [ ] Device identity public key, signed prekey, and one-time prekeys are stored in `key-db`; only public material is accepted.
- [ ] Signed prekey signatures are verified with Bouncy Castle; no libsignal native code runs on the server.
- [ ] `POST /messages` accepts ciphertext envelopes plus `clientMessageId`, idempotent by `(senderDeviceId, clientMessageId)`.
- [ ] `seq` is monotonic per conversation; history pages by `beforeSeq`; long-poll waits on `afterSeq`.
- [ ] The gateway routes to Key and Message services, propagates the correlation ID, and exposes health.
- [ ] No plaintext or private key is accepted, stored, or logged anywhere in the flow.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md

## Notes

- Adopted 2026-12-02 from issue #9; the acceptance list is preserved from the original issue and absorbs #8 and #11.
- Waits on the conventions ADR (story 1.4, issue #6): the envelope, error model, and idempotency header are fixed there before these endpoints are coded.
