# DevFlow Project Memory — team-management

Bootstrap record; superseded entries happen only after `Mark as Done` (workflow-policy).

## Project snapshot (init-project, 2026-12-11)
- Java 26 / Spring Boot 4.1.1 / Spring Modulith 2.1.1, Maven (mvnw). Spock/Groovy 5.1.x test harness.
- Modules so far: `shared` kernel + `identity` + `team` + `webui`; hexagonal + Modulith packaging per ADR-0001..0004
  (see `architecture.md`). Arch rules spec-enforced in `src/test/groovy/.../architecture/`
  (`ModuleStructureSpec`, `ModularitySpec`, `DomainPuritySpec`).
- CI gate: `./mvnw verify` (PR-only, required check). Integration specs need Docker (Rancher Desktop);
  Testcontainers 2.x base class `PostgresIntegrationSpec` (shared PG container per JVM, fixed clock 2026-09-01).
- Shared seams from `com.decoupledx:decoupledx-common` (GitHub Packages); local dev needs `./mvnw install` in that repo once.
- Delivery gate (owner rule): no commit/push/PR/merge until the owner says "go-live" — DevFlow `delivery: none` mirrors this.
- Reference project: `../reservation-system` (ADRs, conventions).
