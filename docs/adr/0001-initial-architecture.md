# ADR-0001: Initial PhoenixSeal Architecture

- Status: Accepted
- Date: 2026-12-01
- Deciders: Tarek Husein

## Context
PhoenixSeal is a backend-only, REST-first messaging platform requiring client-side E2E, multi-device support, configurable retention, and a free/low-cost MVP deployment.

## Decision
- Use Java 21, Spring Boot 4.2.x, Spring Cloud 2026.0.x, Maven monorepo.
- Use microservices with DB-per-service and event-driven integration.
- Use Signal Protocol (`libsignal-client`) on clients; store only public keys/ciphertext on server.
- Use PostgreSQL, Redis, Kafka/Redpanda, Keycloak; deploy local on Podman/kind or k3s, cloud MVP on OCI Always Free ARM + k3s.
- Use GitHub Actions + GHCR; GitHub Projects for planning.

## Consequences
- Strong privacy boundary for message content.
- More complexity in key/device management and multi-device receipt handling.
- Must manage AGPL/native dependency constraints for libsignal.

## Alternatives considered
- Monolith-first: simpler, but weaker portfolio/service-boundary goal.
- Repo-per-service: rejected initially due to overhead for solo MVP.
