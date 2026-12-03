# PhoenixSeal

PhoenixSeal is a backend-only, REST-first instant messaging platform inspired by WhatsApp-style messaging. It is designed as a Java microservices project with a core focus on **client-side end-to-end encryption (E2E)**, multi-device support, and pragmatic cloud-native deployment.

> Status: Phase 0 foundations / early scaffold.

## Key goals

- **Client-side E2E**: server stores ciphertext envelopes and public key material only; private keys never leave client devices.
- **Multi-device from day one**: per-device keys, cursors, receipts, and presence.
- **Microservices architecture**: clear service boundaries, DB-per-service, event-driven integration.
- **Portfolio + small MVP**: production-minded patterns with a free/low-cost deployment path.

## Repository layout

```text
phoenix-seal/
  pom.xml                  # Maven parent
  libs/
    common/                # shared utilities (errors, correlation, etc.)
    contracts/             # shared DTOs/event contracts
  services/
    gateway/               # Spring Cloud Gateway
    key-service/           # public key bundles/prekeys
    user-service/          # users, contacts, blocks, devices
    conversation-service/  # conversations, participants, retention policy
    message-service/       # ciphertext messages, seq, idempotency, outbox
    notification-service/  # delivery/read receipts
    presence-service/      # device/user presence
    retention-worker/      # retention enforcement
  infra/
    compose/               # local Podman/Docker Compose dependencies
    k8s/                   # Kubernetes manifests
  docs/
    adr/                   # Architecture Decision Records
  .github/workflows/       # CI
```

## Tech stack (current baseline)

- Java 21 (Temurin)
- Spring Boot 4.2.0
- Spring Cloud 2026.0.0
- Maven (wrapper included after bootstrap)
- Podman / Podman Compose for local dependencies
- GitHub Actions for CI
- Planned: Keycloak, PostgreSQL, Redis, Redpanda/Kafka, MinIO/R2, k3s

## Build

```bash
# Unix
./mvnw -B -ntp -DskipTests package

# Windows
.\mvnw.cmd -B -ntp -DskipTests package
```

## Local development (planned)

Local infrastructure dependencies will be provided under `infra/compose/` (Postgres, Redis, Redpanda, Keycloak, MinIO). See `infra/compose/README.md` once added.

## Documentation

- `docs/` - ADRs and design notes
- Project GAD/checklist live in the owner's local planning docs during early setup.

## License

Apache License 2.0. See [LICENSE](LICENSE).

The server contains no Signal Protocol library code. The client will link `libsignal-client` (AGPL-3.0); that decision is tracked separately (Q-009) and must be settled before any client is distributed.
