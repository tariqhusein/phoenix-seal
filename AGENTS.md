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

## Sync after story implementation

When you finish or mark a story as **done**, make sure the local backlog and the remote GitHub issue stay in lockstep. Do the following steps:

1. Confirm the story's GitHub issue number and title match the local ticket ref. Example: `gh issue view 22 --repo tariqhusein/phoenix-seal` → title "Encrypted media moves through presigned URLs", state CLOSED when the local tracker shows `done`.
2. Update the local tracker state via `tickets.py`:
   ```
   uv run "{project-root}/_bmad/method/scripts/tickets.py" --project-root "{project-root}" status <folder>
   ```
   Then mirror the changes into the leaf file(s):
   ```
   uv run "{project-root}/_bmad/method/scripts/tickets.py" --project-root "{project-root}" mirror <folder>
   ```
   (run without arguments to mirror everything in the folder; pass `--synced` if needed.)
3. If a ticket's entry has no leaf file yet, pull it first with `tickets.py pull <id>`.
4. Re-run `tickets.py next` or `status` to reflect the new state, and close the matching GitHub issue once the local state is `done`.

This keeps the backlog, the board, and the tracker in lockstep and prevents drift where a ticket becomes done locally but the issue stays open. Note: only an unattended run's orchestrator honors the row's `plan_checkpoint` and `done_checkpoint`; manual `mark` writes only the plan on the repo store.

## Close epic when all stories done

When every story in an Epic has `state: done` (and `tracker_status: done` in its frontmatter), add `status: done` and `tracker_status: done` to the Epic's frontmatter (`<epic>-<slug>.md`). Then mirror the change:

```
uv run "{project-root}/_bmad/method/scripts/tickets.py" --project-root "{project-root}" mirror <epic-folder>
```

This keeps the Epic's remote-visible state synchronized with its children. If the Epic has no tracker id, `status: done` is purely local; if it has a remote tracker id, the epic should match the tracker's closed state.

Example: Epic 4 (epic-realtime-and-media) has stories 4.1, 4.2, 4.3 all marked `done`; after syncing, add `status: done` and `tracker_status: done` to `epic-realtime-and-media.md` frontmatter so its remote/board reflects completion.

## Branch naming and commit conventions

- Always create a feature branch off `main`; never commit directly to `main`.
- Branch name format: `<issue-number>-<slugified-title>` where the issue number is the GitHub issue id and the title is a short kebab-case slug of the issue/story title (e.g. `22-encrypted-media-moves-through-presigned-urls`).
- Commit messages follow conventional commits: `<type>(<scope>): <subject>`, where type is one of `feat`, `fix`, `docs`, `chore`, `test`, `refactor`, `build`, `ci`, `perf`, `revert`, `style`. Example: `feat(media-service): add presigned URL upload/download endpoint`.
- Every branch must be linked to exactly one GitHub issue; close the issue when the local ticket state is `done`.

<!-- /bmad:context -->
