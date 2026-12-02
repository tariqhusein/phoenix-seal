<!-- bmad:context -->
<!-- Verified 2026-12-02 against c45a503. Managed by bmad-project-context; edits inside this block are replaced on refresh. Keep anything you want preserved outside the markers. -->

## PhoenixSeal

Backend-only, REST-first instant messaging platform (WhatsApp-style), currently a Phase 0 scaffold. Java 21, Spring Boot 4.2.0, Spring Cloud 2026.0.0, Maven monorepo of 8 services plus `libs/common` and `libs/contracts`. Architecture decisions live in `docs/adr/`; the root `*.md` planning docs are unversioned drafts that disagree with the code and each other.

## Policy

- `main` is PR-only: never commit or push directly to `main`; branch and open a PR.
- The repo is public. Never commit secrets; use GitHub Actions secrets, Kubernetes secrets, or Bitwarden. `.env` files are gitignored.
- Never store plaintext message content or private keys server-side: `key-service` holds public key material only, and message rows hold ciphertext envelopes.

## Where things are

- Shared DTOs and event contracts: `libs/contracts`; shared utilities: `libs/common`. Both are POM-only today.
- Services live in `services/`, ports 8080–8087: gateway, key, user, conversation, message, notification, presence, retention.
- Local dependencies: `infra/compose/docker-compose.yml`; setup and ports are in `infra/compose/README.md`. `infra/k8s/` is empty.
- Add an ADR by copying `docs/adr/0000-template.md` to the next 4-digit number. BMAD planning artifacts go to `_bmad-output/`.

## Running and verifying

- Use the Maven wrapper — `./mvnw`, or `.\mvnw.cmd` on Windows. No system Maven is installed; Java 21 is required.
- CI runs `./mvnw -B -ntp -DskipTests package`, then `./mvnw -B -ntp test`, on Temurin 21.
- No test sources exist yet; a green `./mvnw test` runs zero tests and proves nothing.

## Conventions that differ from defaults

- Base package is `io.phoenixseal.<service>` (e.g. `io.phoenixseal.user`); group id `io.phoenixseal`.
- No service reads another service's database; each service owns its store (ADR-0001).

## Known pitfalls

- The planning docs are stale drafts: `phoenix-seal-gad.md` names `libs/security-contracts/`, but the real module is `libs/contracts/`. Follow the tree, not the docs.

<!-- /bmad:context -->
