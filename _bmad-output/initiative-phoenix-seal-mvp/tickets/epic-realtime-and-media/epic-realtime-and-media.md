---
tracker_id: "20"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/20"
type: epic
title: "Realtime and media"
parent: initiative-phoenix-seal-mvp
covers: ["R4"]
sources: ["phoenix-seal-gad.md", "messaging-backend-architecture.md", "java-microservices-setup.md"]
companions: []
after: ["epic-delivery-presence-retention"]
refined: false
risk: medium
---

# Realtime and media

## Description

Close the polling gap and carry media. The gateway keeps authenticated socket connections and pushes events; the Media Service hands out presigned URLs so bytes never transit the application services and the server never sees plaintext.

## Outcome

A connected client is notified the moment a message lands, and a user sends a photo the server cannot read.

## Done when

- Authenticated WebSocket/SSE connections receive `message.created.v1` fanout for their own devices.
- Long-poll remains a documented fallback and returns the same result.
- Upload and download use presigned URLs against MinIO locally and R2 in the cloud.
- Retention deletion removes blobs together with their metadata row.

## Boundaries

- Belongs to epic-delivery-presence-retention: receipt state; this epic only transports it.
- Belongs to epic-production-hardening: cloud deployment and operations.
- Non-goal: transcoding, thumbnails, previews, and any server-side decryption.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/initiative-phoenix-seal-mvp.md, Requirements R4
- architecture — phoenix-seal-gad.md, §2.3, §7.1, §11.1
- architecture — messaging-backend-architecture.md, §10
- source — java-microservices-setup.md, §3 (MinIO/R2)

## Notes

- refined: false — scope agreed; requirements land when the epic is refined.
- Decision 2026-12-02: Realtime and media are separate stories because media is useful without sockets and sockets must not wait on storage.
