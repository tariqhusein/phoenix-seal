# PhoenixSeal — Online Services Setup Checklist

_Working document. Tick items off as you complete them. Update the Decision Log as choices are made._

**Related:** `messaging-backend-architecture.md`, `phoenix-seal-gad.md`

**Project:** PhoenixSeal  
**Repo:** `tariqhusein/phoenix-seal`  
**Maven groupId:** `io.phoenixseal`  
**Container images:** `ghcr.io/tariqhusein/phoenix-seal-<service>:<git-sha>`

Last updated: 2026-12-01

---

## 0. Foundations (do these first)

- [x] **Password manager** — Bitwarden desktop 2026.11.0 + Bitwarden CLI (`bw` 2026.11.1) installed. Next: create/verify account at <https://vault.bitwarden.com/> and install browser extension.
- [ ] **Use a unique strong password + MFA** for every service in this list. Prefer passkeys/TOTP over SMS.
- [ ] **Never commit secrets** to git. Use GitHub Actions Secrets / Kubernetes Secrets / `.env` files excluded by `.gitignore`.
- [ ] Confirm Git identity on this machine (already set): `Tarek Husein <Tarek.husein88@gmail.com>`.

---

## 1. GitHub — source control, CI/CD, and container registry ✅ START HERE

Free tier: unlimited public/private repos, 2,000 Actions minutes/month on private repos (standard Linux), unlimited standard-runner minutes on public repos, Dependabot, GHCR container storage/bandwidth currently free.

- [ ] Create/verify GitHub account: <https://github.com/join>
- [ ] Enable **two-factor authentication**: <https://github.com/settings/security>
- [ ] Decide repository visibility (see Decision Log): **public** if you want free SonarCloud; **private** if code must stay hidden.
- [x] Generate an SSH key on this machine — created as `~/.ssh/key` and `~/.ssh/key.pub`.
- [ ] Add the public key to GitHub: <https://github.com/settings/keys>
  ```powershell
  Get-Content "$env:USERPROFILE\.ssh\key.pub" | Set-Clipboard
  ```
- [ ] Test the connection:
  ```powershell
  ssh -T git@github.com
  ```
- [ ] Create repo `phoenix-seal` with:
  - [ ] README.md
  - [ ] `.gitignore` for Java/Maven
  - [ ] No license yet unless you want one
- [ ] Clone it locally to your development folder.
- [ ] Protect `main` branch: require pull request, require status checks, dismiss stale approvals.
- [ ] Enable **Dependabot**: security alerts + version updates for Maven and GitHub Actions.
- [ ] Enable **GitHub Actions** for the repo; confirm workflows can write packages (`permissions: packages: write`) for GHCR pushes.
- [ ] Confirm GHCR access: images will be pushed as `ghcr.io/<your-user>/<service>:<tag>`.
- [ ] First verification: push a test commit, confirm the Actions tab shows a green run.

**Credentials/artifacts to save in password manager:** GitHub password, 2FA recovery codes, SSH key passphrase.

---

## 2. Project management — GitHub Projects (recommended)

Free with GitHub. Best fit because it integrates directly with issues, PRs, branches, and Actions.

- [ ] Create a GitHub Project for the repo: **Repository → Projects → New project** (Board or Table view).
- [ ] Add fields/views:
  - [ ] Status: `Backlog`, `Ready`, `In Progress`, `In Review`, `Blocked`, `Done`
  - [ ] Priority: `P0`, `P1`, `P2`
  - [ ] Size: `XS/S/M/L`
  - [ ] Iteration or Milestone (2-week cadence)
- [ ] Create initial labels in the repo: `service:user`, `service:conversation`, `service:message`, `service:key`, `service:notification`, `service:presence`, `infra`, `security`, `docs`, `bug`, `enhancement`.
- [ ] Add issue templates: bug report, feature/task, and architecture decision record (ADR).
- [ ] Create initial epics/issues from the architecture phases:
  - [ ] Phase 0 — foundations (repo, Maven skeleton, CI, GHCR, local k8s)
  - [ ] Phase 1 — encrypted walking skeleton (Key Service + Message Service)
  - [ ] Phase 2 — identity and conversations
  - [ ] Phase 3 — delivery, presence, retention
  - [ ] Phase 4 — realtime and media
  - [ ] Phase 5 — polish
- [ ] Use PR keywords to auto-close issues, e.g. `Closes #12`.
- [ ] Verify: create a test issue, move it across the board, close it via PR/merge.

**Alternatives (free):** Jira Free (10 users, 2 GB, 100 automation runs/month), YouTrack Cloud (10 users, full features except branding), Linear Free (unlimited members but 2 teams / 250 issues), Plane/OpenProject self-hosted.

---

## 3. SonarCloud — free code quality (public repos)

- [ ] Sign in with GitHub: <https://sonarcloud.io/>
- [ ] Import the `phoenix-seal` repository (requires public repo on the free plan).
- [ ] Generate a `SONAR_TOKEN` and save it in password manager.
- [ ] Add `SONAR_TOKEN` as a GitHub Actions secret in the repo.
- [ ] Verify: a PR gets a SonarCloud quality-gate check.

_Skip this if the repo is private and you don't want a paid plan._

---

## 4. Oracle Cloud — free cloud host for k3s Kubernetes

Free "Always Free" allowance: 2 ARM OCPU + 12 GB RAM, 200 GB block storage, 10 TB/month egress. Card required for identity verification. Home region only.

- [ ] Sign up: <https://www.oracle.com/cloud/free/>
- [ ] Enable MFA on the OCI account.
- [ ] Choose your **home region** carefully — Always Free resources must live there.
- [ ] Generate an SSH key pair for the VM (can reuse a dedicated one, not the GitHub key).
- [ ] Create an **Ampere A1 (VM.Standard.A1.Flex)** instance: 2 OCPU / 12 GB, Ubuntu 24.04 arm64.
- [ ] Open ports: SSH (22), HTTP (80), HTTPS (443), and NodePort range if needed for k3s.
- [ ] Save in password manager: OCI account, VM public IP, SSH private key/passphrase.
- [ ] Verify: `ssh ubuntu@<public-ip>` works.
- [ ] Later: install k3s and save the kubeconfig as a GitHub Actions secret (`KUBE_CONFIG`).

---

## 5. Database — pick one free PostgreSQL provider

### Option A — Neon (recommended for many small DBs / branching)
- [ ] Sign up: <https://neon.com/>
- [ ] Create a project per service (or one shared dev project initially).
- [ ] Save connection strings in password manager / GitHub Secrets.
- [ ] Note: free compute scales to zero after 5 minutes and auto-wakes; 1 GB storage per project, 100 projects.

### Option B — Supabase (if you also want auth/storage/auto-API)
- [ ] Sign up: <https://supabase.com/>
- [ ] Create project; save connection string and service-role key.
- [ ] Note: 500 MB DB, 2 active projects, free projects pause after 1 week of inactivity.

- [ ] Decision made (see Decision Log).
- [ ] Verify: connect from IntelliJ/DBeaver and from a service locally.

---

## 6. Optional services (add only when needed)

- [ ] **Upstash Redis** — free tier for caching/rate limiting: <https://upstash.com/>
- [ ] **Cloudflare** — free DNS, tunnels, object storage (R2): <https://dash.cloudflare.com/sign-up>
- [ ] **Grafana Cloud** — free tier alternative to self-hosted Grafana/Prometheus: <https://grafana.com/auth/sign-up/create-user>
- [ ] **Auth0 / Clerk** — hosted auth alternative to self-hosted Keycloak (free tiers exist, limits change).
- [ ] **Docker Hub** — **not required**; using GHCR instead.
- [ ] **Maven Central publishing (Sonatype)** — not required unless you publish libraries.

---

## 7. Local-machine prerequisites (not online accounts, but required)

- [x] Temurin JDK 21 installed (`JAVA_HOME` set)
- [x] Git installed and identity configured
- [x] IntelliJ IDEA 2025.3 installed
- [x] Podman Desktop + Podman CLI installed
- [ ] WSL2 fully enabled after reboot — verify `wsl --status`
- [ ] Install Maven locally: `scoop install maven`
- [ ] Install `kind` for local Kubernetes (with Podman provider) or use k3s inside WSL2

---

## Decision Log

| Decision | Chosen | Notes |
|---|---|---|
| Repo visibility | _public / private_ | Public enables free SonarCloud. |
| Default branch protection | _enabled_ | Require PR + status checks. |
| CI/CD | GitHub Actions | Already selected. |
| Container registry | GHCR | Already selected. |
| Project management | GitHub Projects | Free, native to GitHub issues/PRs. Jira/YouTrack/Linear as alternatives. |
| Project name | PhoenixSeal | Repo `phoenix-seal`, groupId `io.phoenixseal`. |
| Backend stack | Java 21 + Spring Boot 4.2.x + Spring Cloud 2026.0.x | Upgraded skeleton to Boot 4.2.0 / Cloud 2026.0.0. |
| Local Kubernetes | kind + Podman _or_ k3s in WSL2 | Decide after reboot. |
| Cloud host | Oracle Cloud Always Free ARM + k3s | No permanent free managed K8s. |
| PostgreSQL provider | Neon _or_ Supabase | Neon recommended. |
| Observability | Self-hosted Prometheus/Grafana/Loki _or_ Grafana Cloud | Free options both ways. |
| Auth | Self-hosted Keycloak _or_ hosted provider | Keycloak recommended. |

---

## Quick status

- [x] GitHub — account stage (next: SSH key + repo)
- [ ] Project management (GitHub Projects)
- [ ] SonarCloud
- [ ] Oracle Cloud
- [ ] PostgreSQL provider
- [ ] Optional services
- [ ] Local tooling completion
