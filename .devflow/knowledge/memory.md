# DevFlow Project Memory — team-management

Bootstrap record; superseded entries happen only after `Mark as Done` (workflow-policy).

## Working-style notes (owner-directed)
- **Parallel planning (2026-12-31):** at the start of every planning round, spawn parallel
  read-only explorer agents for independent grounding areas (backend seams / UI seams /
  spec+test fallout / data model) and have one planner synthesize. One implementation agent
  at a time (DevFlow policy). See `decisions.md` 2026-12-31 entry.
- **Reconcile-then-verify discipline:** every resume/acceptance re-checks Git fingerprints
  and mtimes against the last verified evidence; post-verification edits always rerun the
  affected gates (proven repeatedly in RUN-2026-12-22-01 and RUN-2026-12-31-01).
- **State-bookkeeping habits (learned the hard way):** always update the index mirror AND
  the run state in the same script; always fingerprint the exact `git add -A` commit preview
  (worktree diffs exclude untracked files); when a run's JSON shape differs from older runs,
  normalize instead of assuming (FEAT-003's `delivery` field was a string).

## Project snapshot (updated 2027-01-01, post FEAT-003/DONE)
- Java 26 / Spring Boot 4.1.1 / Spring Modulith 2.1.1, Maven (mvnw). Spock/Groovy 5.1.x test harness.
- Modules: `shared` kernel + `identity` + `team` + `playerprofile` + `match` + `matchsides` +
  `ranking` + `season` + `webui` (nine-module decomposition from FEAT-002 v3).
- Shipped features: FEAT-001 (matches + participation voting), FEAT-002 (balanced proposals +
  candidate shadow evaluation + actual-side results + match/ballot close-time lifecycle +
  member-facing match history), FEAT-003 (legacy onboarding import: canonical-phone player
  batches, kick-off-identity match batches with interactive REPLACE/SKIP, per-team import
  lock, interactive duplicate resolution, old single import removed end to end).
- CI gate: `./mvnw verify` (PR-only, required check). Integration specs need Docker (Rancher Desktop);
  Testcontainers 2.x base class `PostgresIntegrationSpec` (shared PG container per JVM, fixed clock 2026-09-01).
- Shared seams from `com.decoupledx:decoupledx-common` (GitHub Packages); local dev needs `./mvnw install` in that repo once.
- Open follow-ups: tournament-import endpoint (the next natural CR — owner deferred it, see
  FEAT-003 plan "Out of scope"); `no-store` headers on import pages (one-line, owner opt-in).
- Delivery gate (owner rule): no commit/push/PR/merge until the owner says "go-live" — DevFlow `delivery: none` mirrors this.
- Reference project: `../reservation-system` (ADRs, conventions).
