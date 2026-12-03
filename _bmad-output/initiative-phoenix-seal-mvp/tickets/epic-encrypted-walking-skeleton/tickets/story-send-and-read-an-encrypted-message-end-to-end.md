---
tracker_id: "9"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/9"
id: 1
type: story
title: "Send and read an encrypted message end-to-end"
parent: epic-encrypted-walking-skeleton
after: [4]
refined: true
hitl: false
risk: high
tracker_status: backlog
---

# Send and read an encrypted message end-to-end

## Description

A dev-seeded device publishes public key bundles, sends ciphertext envelopes through the gateway, and reads history in order with safe retries. The gateway route, Key Service, and Message Service are proven as one flow rather than as separate layers.

## Requirements

Verify: Two simulated devices on the compose stack publish bundles, exchange a message through the gateway, replay it under the same `clientMessageId`, and page history; the smoke run records send p95 against B-1.

1. **A device publishes only public key material** (R1; ADR-0002 §2.8, §2.7)
   **Given** a JWT whose `sub` is user U and `dev` is device D
   **When** D publishes a bundle to `PUT /api/v1/users/U/devices/D/keys`
   **Then** `204` is returned and `key-db` stores exactly `registrationId`, `identityKey`, `signatureScheme`, the signed prekey, and the one-time prekeys. A body carrying `privateKey`, plaintext, or any field this ADR does not define is `400 validation-failed`; a token whose `sub` is not U is `403 forbidden`; a `registrationId` outside 1–16383 is `400`.

2. **Signed prekeys are verified before they are stored** (R1; ADR-0002 §2.8.1, AD-11)
   **Given** the known-answer vectors from libsignal's `curve25519_test`
   **When** each bundle is published
   **Then** the valid vector returns `204`, while a flipped message, a flipped signature, and a non-canonical `u` each return `400 validation-failed`. The server loads no libsignal code; Bouncy Castle's `Ed25519.verify` runs after the Montgomery-to-Edwards conversion.

3. **Any authenticated device fetches every device's bundle** (R1; ADR-0002 §2.9, INV-2)
   **Given** user U has two devices with published bundles
   **When** any authenticated device calls `GET /api/v1/users/U/keys`
   **Then** `200` carries one entry per device, each with the highest-`keyId` signed prekey and at most one unused one-time prekey marked consumed in the same transaction that selects it. Two concurrent fetches never receive the same prekey; once a device's prekeys are exhausted `oneTimePreKey` is `null`; an unknown user returns `200` with `devices: []`, never `404`.

4. **One send allocates one `seq` and commits with its outbox row** (R2; ADR-0002 §2.1, §2.2, §4)
   **Given** member device D sending to conversation C
   **When** `POST /api/v1/messages` carries `conversationId`, `clientMessageId`, and 1–100 valid envelopes
   **Then** `201` returns `messageId`, `conversationId`, `seq`, `clientMessageId`, `contentType`, and `createdAt`, with `seq` one greater than the conversation's previous value. The message row and its outbox row are written in the same transaction, and a rolled-back transaction returns that `seq` rather than leaving a gap.

5. **A replay returns the original, and a conflict writes nothing** (R2; ADR-0002 §3)
   **Given** a completed send under `(senderDeviceId, clientMessageId)`
   **When** the identical canonical body is sent again
   **Then** `200` returns the original `messageId`, `seq`, and `createdAt`, with no new row, `seq`, or outbox event. A different canonical body under the same key returns `409 idempotency-conflict` and writes nothing; an `Idempotency-Key` header that differs from `clientMessageId` returns `400 validation-failed`.

6. **History pages ascending and exposes only the caller's envelope** (R3; ADR-0002 §5, §2.3)
   **Given** messages in conversation C and a caller device
   **When** `GET /api/v1/conversations/C/messages` is called with `beforeSeq`, `afterSeq`, or neither, plus `limit`
   **Then** every page is ascending by `seq` regardless of direction, `hasMore` matches whether another page exists, and `nextBeforeSeq`/`nextAfterSeq` carry the boundary values. A `limit` above 100 is `400 validation-failed`, so no page can exceed the 100-message half of B-2. `messages[].envelope` is the entry addressed to the caller's device or `null` when that device has none (the sending device thus sees `null`), and another device's envelope is never returned.

7. **Long-poll holds the request and never loses the cursor** (R3; ADR-0002 §5)
   **Given** `afterSeq` at the conversation's head
   **When** the request carries `wait=30`
   **Then** it holds until a message is committed or the wait expires. A new message returns `200` ascending with the updated `nextAfterSeq`; a timeout returns `200` with `messages: []` and `nextAfterSeq` echoing the request's `afterSeq`. `wait` without `afterSeq`, or with both `beforeSeq` and `afterSeq`, is `400 validation-failed`. The gateway route does not time out below 35 seconds.

8. **Every failure is RFC 7807 with a catalog code** (R5; ADR-0002 §6)
   **Given** the failure paths: malformed body, missing token, non-member caller, unknown conversation, replay conflict, over-size ciphertext, wrong `Content-Type`, and an unknown route
   **When** each is triggered
   **Then** each response is `application/problem+json` with `type`, `title`, `status`, `detail`, `instance`, `code`, and `correlationId`; `errors[]` appears only on `validation-failed` and is non-empty there. `detail` contains no ciphertext, key material, token, stack trace, SQL, or peer hostname.

9. **One correlation ID ties request, response, logs, and event** (R5; ADR-0002 §7)
   **Given** a send carrying a valid, invalid, or absent `X-Correlation-ID`
   **When** it completes
   **Then** the response echoes the winning value (a generated v4 UUID when absent or invalid, never a `400`), the request's log lines carry it under MDC key `correlationId`, and the outbox row and its event will carry the same `correlationId`. A service called without the header generates one itself.

10. **The flow works through the gateway, and health is honest** (R5; ADR-0002 §1, §9)
    **Given** the compose stack with the gateway in front of the two services
    **When** the two devices call the gateway
    **Then** key and message requests return the same shapes and statuses as direct calls, and the gateway's no-route `404` uses the problem shape. Gateway liveness is `UP`; key and message readiness are `UP` only with their own database reachable; message readiness does not depend on the broker; `management.endpoint.health.probes.enabled` is explicitly `true` and health details are hidden.

11. **The storage boundary holds end to end** (C1, C2; ADR-0002 §2.7, AD-9)
    **Given** a completed send and read
    **When** rows, log lines, error bodies, metric labels, and the outbox row are inspected
    **Then** every stored field is in the ADR §2.7 left column and none from the right column, no log or error carries a ciphertext fragment or plaintext, and each service opens only its own database — a Testcontainers run wires `key_db` to key-service and `message_db` to message-service with no cross-datasource query.

12. **The send budget is measured, not assumed** (R6; arch-epic B-1, OQ-2)
    **Given** the documented compose smoke load — 1 message per second across 20 conversations, the dev seed's fixed ids
    **When** the run completes
    **Then** the observed send p95 and p50 are recorded in the epic's Notes against B-1 (≤ 300 ms) with the date and load. This is a recorded measurement, not a CI gate; Tarek confirms it at acceptance.

## Constraints

- ADR-0002 is normative. No request, response, error, or event shape is restated here with a difference.
- Server-side verification uses Bouncy Castle only; no libsignal native code runs on the server (D-017).
- Local compose only: no Kubernetes, managed cloud, or external broker.

## Boundaries

- Must not change: D-014 (multi-device), D-015 (end-to-end content), the `/api/v1` base path, keyset pagination by `seq`, and the single send transaction.
- Not here: the outbox relay, topic creation, retry behaviour, and duplicate suppression — story 1.2.
- Not here: real Keycloak identity, conversation membership projection, and the device registry — epic #12; this epic uses a dev JWT and the dev seed.
- Not here: receipts, presence, realtime push, retention, and group fanout.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/epic-encrypted-walking-skeleton.md
- architecture — docs/adr/0002-api-event-and-envelope-conventions.md, §1–§7, §9
- architecture — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton.md, Story seam contracts; AD-1–AD-11; dev seed; Build-order seam
- contract — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-encrypted-walking-skeleton/arch-epic-encrypted-walking-skeleton/contract.yaml
- source — docs/adr/0001-initial-architecture.md
- source — phoenix-seal-gad.md, §8.2, §8.3, §9.1, §10, §11.1

## Notes

- Refined 2026-12-03 against the accepted ADR-0002, in the same pass that settled the repository license.
- B-2's 3 MiB half is a budget, not a rule in ADR-0002 §5; this story proves the 100-message half, and the byte bound stays a measurement target. If it is meant to bind, ADR-0002 §5 needs the rule.
- R5 is split: story 1.4 fixed the contract text; this story proves the runtime — `application/problem+json`, the catalog `code`s, and one correlation ID on response, log, and outbox row.
- Story 1.1 lands the outbox row inside the send transaction from its first commit; story 1.2 adds the relay, topic creation, retry, and duplicate suppression (arch-epic, "Build-order seam"). The handoff is deliberate so #10 does not rewrite a tested transaction.
- Owns the send half of R6: the smoke run at 1 msg/s across 20 conversations records send p50/p95 against B-1 in the epic's Notes. Tarek confirms; it is not a CI gate (OQ-2).
- Dev seed ids for the smoke test come from the arch-epic: conversation `00000000-0000-4000-8000-000000000001`; user `…0011` with devices `…0111` and `…0112`; user `…0021` with device `…0211`; user `…0031` is deliberately not a member, for the `403` path.
- Also correct the stale Redis "idempotency support" line in `infra/compose/README.md` in this story's pull request; ADR-0002 §3.2 puts send idempotency in Postgres only.
- Bouncy Castle `bcprov-jdk18on` 1.87 is pinned in the root `dependencyManagement`; only key-service uses it.
