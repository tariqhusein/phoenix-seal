---
tracker_id: "24"
remote: "https://github.com/tariqhusein/phoenix-seal/issues/24"
id: 1
type: story
title: "The deployed MVP is observable and resilient"
parent: epic-production-hardening
after: ["epic-realtime-and-media"]
refined: false
hitl: true
risk: high
tracker_status: backlog
---

# The deployed MVP is observable and resilient

## Description

The MVP runs on the OCI Always Free k3s target with metrics, logs, tracing, and resilience around synchronous calls, so an operator can see health and survive a dependency blip.

## Requirements

Verify: The deployed stack serves health and metrics; a scrape shows request latency; a forced dependency timeout returns a bounded error without a retry storm; logs carry the correlation ID.

- [ ] Actuator health, info, and metrics endpoints are exposed on every service.
- [ ] Prometheus scrapes the services; Grafana or a documented alternative shows the dashboard.
- [ ] OpenTelemetry tracing is wired where multi-service flows justify it.
- [ ] Resilience4j timeouts, retries, and circuit breakers guard synchronous calls; no retry lacks idempotency.
- [ ] Correlation IDs appear in logs across the flow.
- [ ] Images are built and pushed to GHCR and deployed to the OCI k3s target.

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-production-hardening/epic-production-hardening.md
- architecture — phoenix-seal-gad.md, §12.2, §13
- source — java-microservices-setup.md, §4–§6

## Notes

- Adopted 2026-12-02 from issue #24, extended with the deployment step so go-live is not a standalone ticket.
- hitl: the OCI account, k3s cluster, and deployment credentials are provisioned by a person.
