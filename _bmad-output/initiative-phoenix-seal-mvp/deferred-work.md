# Deferred Work

- source_plan: `_bmad-output/initiative-phoenix-seal-mvp/plan-oas-specs-per-service.md`
  summary: `HistoryService` drops the newest row from a default or `beforeSeq` history page, so clients can miss messages the specs and ADR-0002 §5 promise.
  evidence: `HistoryService.history` fetches `limit+1` rows descending, reverses them to ascending, then keeps `subList(0, limit)` (`HistoryService.java:69-71,95-97,167-173`). With 10 messages and `limit=3`, the default page and `beforeSeq=11` both return seq 7-9 instead of 8-10; walking backwards then also skips seq 6. The `afterSeq` path is correct, so a long-poll loop can still surface the newest message.

- source_plan: `_bmad-output/initiative-phoenix-seal-mvp/plan-oas-specs-per-service.md`
  summary: Message send emits 400 for oversized ciphertext instead of the ADR-mandated 413, its 413 branch is unreachable, and no whole-body 4 MiB guard exists.
  evidence: `SendService.send` validates first (`SendService.java:78-83`); a decoded ciphertext outside 1-16,384 bytes becomes field code `too-large` on a 400 (`:358-364`). The 413 branch (`:116-119`) only fires when the serialized envelopes exceed 4 MiB, which 100 valid envelopes (~2.3 MiB) cannot reach, and no `Content-Length`/whole-body guard exists. ADR-0002 §2.3 and §2.6 require 413 for an oversized decoded ciphertext and for a body over 4 MiB.

- source_plan: `_bmad-output/initiative-phoenix-seal-mvp/plan-oas-specs-per-service.md`
  summary: Key-service publish declares 413 in its spec but never enforces or emits the ADR-mandated 4 MiB body bound.
  evidence: `KeyBundleService.publish` (`KeyBundleService.java:51-106`) validates fields and prekey counts but never checks body size, and `GlobalProblemHandler` maps no exception to 413. ADR-0002 §2.8 says the whole key body obeys the §2.6 4 MiB bound, so a client cannot rely on the documented 413.

- source_plan: `_bmad-output/initiative-phoenix-seal-mvp/plan-oas-specs-per-service.md`
  summary: Some 400 `validation-failed` responses carry no `errors[]`, contradicting ADR-0002 §6 and the specs' `BadRequest` description.
  evidence: The more-than-200-unused-prekeys rejection throws 400 with `null` errors (`KeyBundleService.java:102-105`); `GlobalProblemHandler` only sets `errors` when the list is non-empty. ADR-0002 §6 requires `errors[]` present and non-empty for `validation-failed`.

- source_plan: `_bmad-output/initiative-phoenix-seal-mvp/plan-oas-specs-per-service.md`
  summary: History cursors are documented as `int64` but bound as `Integer`, so a 64-bit cursor fails with 500 instead of 400.
  evidence: `HistoryController.java:29-33` binds `beforeSeq`, `afterSeq`, `wait`, and `limit` as `Integer`, while `messages.seq` is `bigint` and the spec's response fields are int64. A cursor above 2^31-1, including a server-emitted `nextAfterSeq`, raises a type mismatch that the catch-all `Exception` handler turns into 500 rather than the documented 400.
