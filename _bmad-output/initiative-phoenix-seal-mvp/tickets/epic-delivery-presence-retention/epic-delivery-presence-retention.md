---
tracker_id: "16"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/16"
type: epic
title: "Delivery, presence, retention"
parent: initiative-phoenix-seal-mvp
covers: ["R3"]
sources: ["phoenix-seal-gad.md", "messaging-backend-architecture.md"]
companions: []
after: ["epic-identity-and-conversations"]
refined: false
risk: high
---

# Delivery, presence, retention

## Description

The message stops being a row and becomes a delivered thing: devices report delivery and read, the server derives user status, presence follows device heartbeats, and the retention worker deletes what has expired.

## Outcome

A sender sees a message move pending → delivered → read, a contact sees presence, and an expired conversation empties itself.

## Done when

- Receipt upserts are idempotent and user status is `max(device statuses)` with READ > DELIVERED > PENDING.
- Presence turns online on a heartbeat and offline at TTL expiry, derived as any-device-online.
- Expired ciphertext rows are gone and `message.deleted.v1` is emitted once per deletion.
- A restart mid-fanout neither loses nor duplicates a derived status.

## Boundaries

- Belongs to epic-identity-and-conversations: who may read; this epic reports state.
- Belongs to epic-realtime-and-media: pushing status changes to connected sockets.
- Non-goal: FCM/APNs push delivery; only the handoff preparation is in scope.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/initiative-phoenix-seal-mvp.md, Requirements R3
- architecture — phoenix-seal-gad.md, §8.3, §9.2, §9.3
- architecture — messaging-backend-architecture.md, §8–§9

## Notes

- refined: false — scope agreed; requirements land when the epic is refined.
- Decision 2026-12-02: Receipts, presence, and retention are three stories because each is verifiable alone but none is useful before the message event exists.
