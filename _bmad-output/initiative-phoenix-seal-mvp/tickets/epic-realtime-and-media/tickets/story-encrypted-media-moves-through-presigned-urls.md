---
tracker_id: "22"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/22"
id: 2
type: story
title: "Encrypted media moves through presigned URLs"
parent: epic-realtime-and-media
after: []
refined: false
hitl: false
risk: medium
tracker_status: backlog
---

# Encrypted media moves through presigned URLs

## Description

A client encrypts a blob, uploads it through a presigned URL, stores only metadata, and another device downloads and decrypts it. The server never holds plaintext.

## Requirements

Verify: Upload and download work against MinIO locally and R2 in the cloud; the stored object is opaque; deleting the message removes the blob; retention expiry removes it too.

- [ ] Presigned upload and download URLs are issued for MinIO locally and R2 in the cloud.
- [ ] Media metadata is stored separately from the blob and owned by the Media Service.
- [ ] The client encrypts before upload; the server stores and returns opaque bytes only.
- [ ] Retention deletion removes the blob together with its metadata.
- [ ] Push and metadata never carry plaintext.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-realtime-and-media/epic-realtime-and-media.md
- architecture — phoenix-seal-gad.md, §11.1, §11.3

## Notes

- Adopted 2026-12-02 from issue #22; the acceptance list is preserved from the original issue.
