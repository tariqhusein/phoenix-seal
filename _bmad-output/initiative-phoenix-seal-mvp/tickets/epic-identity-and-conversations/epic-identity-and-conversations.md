---
tracker_id: "12"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/12"
type: epic
title: "Identity and conversations"
parent: initiative-phoenix-seal-mvp
covers: ["R2"]
sources: ["phoenix-seal-gad.md", "java-microservices-setup.md", "docs/adr/0001-initial-architecture.md"]
companions: []
after: ["epic-encrypted-walking-skeleton"]
refined: false
risk: high
---

# Identity and conversations

## Description

Real identities and the nouns they talk in. Keycloak replaces the walking-skeleton JWT stub, users manage profiles, contacts, blocks, and devices, and conversations gain membership limits and a retention policy that a later epic enforces.

## Outcome

A person signs in with a real account, adds a contact, and starts a 1:1 or ≤20-person conversation whose retention they can change.

## Done when

- Keycloak issues tokens and the gateway rejects a missing or expired token on every protected route.
- A user can create, edit, and remove devices; removal emits `device.removed.v1`.
- A 1:1 and a 20-participant group are created; the 21st participant is refused.
- A retention policy change emits `conversation.retention.updated.v1` and is readable back.

## Boundaries

- Belongs to epic-encrypted-walking-skeleton: ciphertext send and history; this epic only establishes who the sender is.
- Belongs to epic-delivery-presence-retention: enforcing retention on stored messages.
- Non-goal: an admin console and a social graph beyond contacts and blocks.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/initiative-phoenix-seal-mvp.md, Requirements R2
- architecture — phoenix-seal-gad.md, §7.1, §8.1, §9.3
- architecture — messaging-backend-architecture.md, §6–§8
- source — java-microservices-setup.md, §3 (Keycloak)

## Notes

- refined: false — scope agreed; requirements land when the epic is refined.
- Decision 2026-12-02: Token issuance and user/device management are separate stories so identity is verifiable before conversation policy.
