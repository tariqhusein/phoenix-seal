---
tracker_id: "23"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/23"
type: epic
title: "Production hardening"
parent: initiative-phoenix-seal-mvp
covers: ["R5"]
sources: ["phoenix-seal-gad.md", "java-microservices-setup.md", "docs/adr/0001-initial-architecture.md"]
companions: []
after: ["epic-realtime-and-media"]
refined: false
risk: high
---

# Production hardening

## Description

Make it operable and legally shippable: metrics, logs, tracing, resilience around synchronous calls, a security and license review, and a real deploy to the OCI Always Free k3s target.

## Outcome

An operator deploys the MVP, sees health and latency, survives a dependency blip, and knows the license position.

## Done when

- Actuator health, info, and metrics are exposed; Prometheus scrapes them; correlation IDs appear in logs.
- Resilience4j timeouts, retries, and circuit breakers guard synchronous calls, with no retry that lacks idempotency.
- The MVP runs on the OCI k3s target from GHCR images.
- The AGPL question for `libsignal-client` is recorded in an accepted ADR, and the server stays libsignal-free.
- Secret, dependency, and image scanning run in CI.

## Boundaries

- Belongs to epic-realtime-and-media: feature work; this epic only makes it operable.
- Non-goal: multi-node high availability, autoscaling, and paid observability.
- Non-goal: a client distribution decision; the ADR can defer it if the server boundary is explicit.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/initiative-phoenix-seal-mvp.md, Requirements R5
- architecture — phoenix-seal-gad.md, §11.3, §12.2, §13, §14
- architecture — docs/adr/0001-initial-architecture.md
- source — java-microservices-setup.md, §4–§6

## Notes

- refined: false — scope agreed; requirements land when the epic is refined.
- Decision 2026-12-02: Deployment folds into the observability story instead of standing alone as a go-live ticket.
- Open question: AGPL acceptance for `libsignal-client` is still open (GAD Q-009); the review story must close it before any client distribution.
