# Feature specification — Phase 3: Matches and participation voting

> Source: `docs/agents/PROJECT-PLAN.md` §11 Phase 3 (lines 406–409), which
> operationalizes the functional requirements in §6.2 (lines 228–235).
> Stored by DevFlow intake on 2026-12-11. Edits create a new version; the
> approved version is never mutated.

## Phase 3 (from the project plan)

- Implement match lifecycle, eligible members, opt-in/reversible voting, deadlines, and final participant snapshots.
- Add idempotency and concurrency protections.
- Test deadline and membership-change edge cases.

## Functional requirements §6.2 — Match creation and participation voting

- Announce/create a match for a team.
- A new match opens a participation vote visible to team members.
- Members can opt in and reverse their vote while voting is open.
- Default voting deadline: three days before match start, configurable at an appropriate application/team level.
- Use exact timestamps, not implicit midnight boundaries.
- Define behavior for matches created inside the default voting window (for example, open voting immediately and close at the match start, or require explicit handling).
- Persist the final participant snapshot when the match is locked/finalized.
- Prevent unauthorized or duplicate participation ballots and define what happens when membership changes during an open vote.

## Standing constraints that govern this feature (from the plan + AGENTS.md)

- Spock is the sole test-authoring framework; black-box integration tests via MockMvc
  + real PostgreSQL (Testcontainers); domain unit tests dependency-free.
- New `match` module per §4: owns match lifecycle, eligible participants/participation,
  completion snapshot, history. Proposed modules are logical (single Maven project).
- Postgres aborted-transaction rule (AGENTS.md 2026-11-07): constraint races are never
  recovered mid-transaction — translate to 409 inside the adapter or recover as a
  separate unit.
- Cross-module workflows prefer domain events (after-commit, idempotent reactions) per
  AGENTS.md engineering rules; `voting` is a generic match-agnostic module per §4, so
  participation voting likely belongs to the `match` module or a careful seam — a
  planning decision, not decided here.
- Baseline migration `V1__init_schema.sql` is EXTENDED in place (pre-release, decided
  2026-11-07); `mvnw clean` after touching it.
- Team pages are teammates-only; web UI changes need the ui-designer gate
  (mockup acceptance) before any template/CSS work.
