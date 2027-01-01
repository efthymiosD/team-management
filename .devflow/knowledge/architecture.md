# Architecture knowledge — team-management (pointers, not duplication)

Authoritative rules live in the project AGENTS.md and ADR-0001..0004; arch specs enforce:

- `ModuleStructureSpec` — one export per module (`adapter/api`, `@NamedInterface("api")`;
  shared kernel additionally exports `shared/web`; team additionally exports the
  `UnresolvedMatchGuard` outbound port — the one match→team edge, no cycle).
- `ModularitySpec` — Spring Modulith boundaries; one event seam via decoupledx-common
  `SpringDomainEventPublisher` (event_publication, completion DELETE, republish-on-restart).
- `DomainPuritySpec` — flat package-private `domain/`, public interfaces only in `domain/port`,
  immutable snapshots (`…Info`/`…DataValue`), controllers drive domain ports not `adapter.api`.

Postgres aborted-transaction rule (proven 2026-11-07): constraint-race recovery never happens
mid-transaction — translate to 409 inside the adapter, or run recovery as its own unit.

## Import architecture (FEAT-003, superseding the single legacy import)

- **Placement follows dependency direction, not the noun:** the player-import façade lives in
  `team` (`TeamApi.importMembers`, mirrors registration); the match-import façade lives in
  `ranking` (`RankingApi.importHistoricalMatches` — renamed per owner; javadoc records the
  rationale) because the derivations it triggers (standings seeding, rating replay) are
  ranking-owned; the row write stays match-owned via `match::api` `HistoricalResultsApi`
  (generalized: any open season, payload batches, `CLIENT_OFFSET_V1` played time, labels,
  kick-off backstop index). A match-owned façade would need match→ranking — a cycle.
- **Canonical phone rule (`shared/PhoneNumbers`):** stored `+<country code><digits>`, no
  spaces; `00`→`+`; country code required on every profile write path; partial unique index
  `player_profiles_phone_unique` = app-wide identity. Conflicts surface interactively
  (`PayloadConflictException` → 409 ProblemDetail with a duplicates payload → UI warning →
  explicit confirm re-submit); never a silent overwrite.
- **Per-team import lock:** transactional `pg_try_advisory_xact_lock` via `TeamApi.lockImport`
  serializes players-or-matches imports per team (409 `IMPORT_IN_PROGRESS` otherwise).
- **Match identity = team + kick-off instant;** REPLACE is an in-place UPDATE (never
  delete+insert — the `match_results_import_kickoff_unique` backstop makes that a hard rule).
  Fingerprint/hash/batchRef identity retired; `import_batches` is an audit record only.
