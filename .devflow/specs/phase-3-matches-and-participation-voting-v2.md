# Feature specification — Phase 3: Matches and participation voting (version 2)

> Supersedes version 1 (`.devflow/specs/phase-3-matches-and-participation-voting.md`,
> sha256:693ec14368062e266003877e5f3142c851e37deb7081f44b94cfadec4d7bf8bc) per the
> owner's change request of 2026-12-12 (see
> `.devflow/runs/RUN-2026-12-11-01/artifacts/change-request-2026-12-12.md`).
> Edits create a new version; approved versions are never mutated.

## Part 1 — carried over unchanged from version 1

### Phase 3 (from the project plan)

- Implement match lifecycle, eligible members, opt-in/reversible voting, deadlines, and final participant snapshots.
- Add idempotency and concurrency protections.
- Test deadline and membership-change edge cases.

### Functional requirements §6.2 — Match creation and participation voting

- Announce/create a match for a team.
- A new match opens a participation vote visible to team members.
- Members can opt in and reverse their vote while voting is open.
- Default voting deadline: three days before match start, configurable at an appropriate application/team level.
- Use exact timestamps, not implicit midnight boundaries.
- Define behavior for matches created inside the default voting window (for example, open voting immediately and close at the match start, or require explicit handling).
- Persist the final participant snapshot when the match is locked/finalized.
- Prevent unauthorized or duplicate participation ballots and define what happens when membership changes during an open vote.

### Standing constraints that govern this feature (from the plan + AGENTS.md)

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

## Part 2 — owner change request of 2026-12-12 (verbatim, numbering as given)

> Functional requirements changes before we start:
> 1. The match creator can define the required team size from predefined options (10 or 12 or 15 or 18) for a given game on the match creation.
> 2. 10 team members mean 2 teams of 5, 12 -> 2 teams of 6, 15 and 18 are for a tournament format (support for tournaments to be added later)
> 4. The match admins can change the required team size e.g. at any moment before the match start time.
> 5. When the positive votes meet the match criteria, the match state should change to confirmed and further voting should be disallowed.
> 6. If a player retracts their vote the voting automatically opens.
> 7. When the match admin changes the required team size when a match is confirmed, then based on the current opt in voters and current team size the voting is either still closed or reopens (if the team size is raised).
> 8. the match admins can manually confirm a game even if opt-in players are less that the currently confirmed required team size.

Derivations the owner stated or implies: 10 → two sides of 5, 12 → two sides of 6;
15/18 are tournament-format placeholders (tournaments out of scope for MVP). The
confirmation state machine (OPEN → CONFIRMED), quorum auto-confirmation, reopen
semantics, admin size-change, and manual confirmation are now in Phase 3 scope.
Detail semantics (retraction after confirmation, quorum criterion, deadline without
quorum, snapshot timing) were put to the owner for disambiguation on 2026-12-12 —
see the clarification record v2.
