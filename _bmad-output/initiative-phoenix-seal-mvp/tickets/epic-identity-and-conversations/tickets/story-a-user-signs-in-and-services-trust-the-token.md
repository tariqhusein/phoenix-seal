---
tracker_id: "13"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/13"
id: 1
type: story
title: "A user signs in and services trust the token"
parent: epic-identity-and-conversations
after: ["epic-encrypted-walking-skeleton"]
refined: false
hitl: false
risk: high
tracker_status: backlog
---

# A user signs in and services trust the token

## Description

Keycloak issues a token, the gateway validates it, and every downstream service reads the same verified identity instead of the walking-skeleton stub.

## Requirements

Verify: A request without a token is rejected at the gateway; with a valid token it reaches the service carrying the correct user id; an expired token is refused.

- [ ] Keycloak runs locally with a documented realm and client configuration.
- [ ] The gateway validates JWT signatures, issuer, and expiry on protected routes.
- [ ] Services receive a trusted identity context, not a caller-supplied user id.
- [ ] Token and role mapping is documented for user calls and service-to-service calls.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-identity-and-conversations/epic-identity-and-conversations.md
- source — java-microservices-setup.md, §3 (Keycloak)

## Notes

- Adopted 2026-12-02 from issue #13; the acceptance list is preserved from the original issue.
