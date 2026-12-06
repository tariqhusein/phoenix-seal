---
id: 3
type: story
title: "SonarQube shows code coverage measures"
parent: epic-production-hardening
after: []
refined: true
hitl: false
risk: medium
---

# SonarQube shows code coverage measures

## Description

Investigate and fix why SonarQube is not displaying code coverage measures for the PhoenixSeal project. Configure JaCoCo coverage collection, generate reports in CI, and integrate with SonarQube so the dashboard shows coverage percentages for all services and the quality gate enforces thresholds.

## Requirements

1. **JaCoCo coverage collection runs in the build** (R5)
   **Given** a clean workspace
   **When** `./mvnw verify` runs
   **Then** `target/site/jacoco/jacoco.xml` exists for each service module
   **And** the aggregated report at `target/site/jacoco-aggregate/jacoco.xml` exists

2. **CI publishes coverage to SonarQube** (R5)
   **Given** a push to `main` or a pull request
   **When** the CI workflow completes
   **Then** the SonarQube project dashboard shows a coverage percentage for each service
   **And** the quality gate status reflects the coverage threshold

3. **SonarQube quality gate enforces minimum coverage** (R5)
   **Given** the SonarQube project is configured
   **When** coverage on new code falls below 60%
   **Then** the quality gate fails
   **And** the CI job fails with a clear message

4. **Coverage trends are visible per service** (R5)
   **Given** multiple successful CI runs
   **When** viewing the SonarQube project
   **Then** each service module shows its own coverage trend
   **And** the overall project coverage aggregates correctly

## Constraints

- Coverage runs in the `verify` phase, not `test`, so it includes integration tests when they exist
- No service reads another service's database (ADR-0001); coverage is per-module
- SonarQube token is stored in GitHub Actions secrets, never in the repo

## Done when

- `./mvnw verify` produces JaCoCo XML reports for all 8 service modules and the aggregate
- GitHub Actions CI runs SonarQube scan on every push/PR to `main`
- SonarQube dashboard displays coverage for `gateway`, `key-service`, `user-service`, `conversation-service`, `message-service`, `notification-service`, `presence-service`, `retention-worker`
- Quality gate fails the build when new-code coverage drops below 60%

## Boundaries

- Non-goal: branch coverage or mutation testing in this story
- Non-goal: SonarCloud vs self-hosted SonarQube decision (assume SonarCloud for MVP)
- Must not change: the existing `./mvnw -B -ntp -DskipTests package` + `./mvnw -B -ntp test` CI steps still pass

## References

- parent — _bmad-output/initiative-phoenix-seal-mvp/tickets/epic-production-hardening/epic-production-hardening.md
- architecture — .github/workflows/ci.yml
- architecture — pom.xml (root and service modules)
- external — SonarQube documentation: https://docs.sonarsource.com/sonarqube/latest/analyzing-source-code/test-coverage/java/
- external — JaCoCo Maven plugin: https://www.eclemma.org/jacoco/trunk/doc/maven.html

## Notes

- GitHub issue #47
- Sub-issue of Technical debt epic #45
- Assumption: SonarCloud (sonarcloud.io) is used for the MVP; token in `SONAR_TOKEN` GitHub secret
- Assumption: 60% new-code coverage threshold is the starting target; can be raised later
- Open question: whether to exclude generated code (OpenAPI, Lombok) from coverage — decide during implementation
- Decision 2026-12-06: Added as story 5.3 under epic-production-hardening; refines GitHub issue #47
