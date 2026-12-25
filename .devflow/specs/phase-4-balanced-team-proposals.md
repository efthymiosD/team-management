# Feature specification — Phase 4: balanced team proposals

> Source: `docs/agents/PROJECT-PLAN.md` §11 Phase 4 (lines 411–415), which
> operationalizes §6.3 Team splitting (lines 237–254); module + model context
> from §4 (`teamassignment`) and §5 (Team Assignment concept). Stored by DevFlow
> intake on 2026-12-22. Edits create a new version; the approved version is
> never mutated.

## Phase 4 (from the project plan)

- Implement a pure/testable balancing algorithm.
- Use ranking/history inputs, balance scoring, and pairing penalties.
- Persist proposals and final assignments.
- Add deterministic/data-driven Spock tests for balance quality and edge cases.

## Functional requirements §6.3 — Team splitting

- Propose two dynamically formed sides from eligible opt-in players.
- Aim to balance the sides using ranking position and available performance data, including win-rate estimates.
- Encourage different teammate/opponent combinations across games.
- Permit an authorized user to review and adjust the proposal before it becomes final.
- Persist both the proposal and final assignment, including enough input/output information to audit or reproduce decisions.

Suggested initial algorithm:
1. Obtain eligible players.
2. Estimate player strength using ranking and available history.
3. Generate candidate splits.
4. Score candidates by side-strength imbalance.
5. Penalize repeated pairings and repeated side assignments.
6. Choose a good candidate and expose it as a proposal.
7. Allow manual changes and preserve the final outcome.

Do not use raw win rate as the only skill measure. Small sample sizes can produce misleading estimates, and win rate depends on teammates/opponents. Consider minimum sample thresholds or a smoothed estimate. A stored random seed may help reproduce and debug a proposal. Do not introduce machine learning for the MVP.

## Module + model context (§4 / §5)

- Proposed `teamassignment` module owns: eligible-player input to team splitting; proposed assignment of players to two sides; balancing score and assignment algorithm; historical pairing/side-assignment penalties; manual adjustments and final assignment record.
- §4 note: "`teamassignment` may begin as a cohesive package within `match` if that fits the existing module conventions, while preserving a clean boundary for the algorithm." — "Keep the balancing algorithm independently testable and as framework-independent as possible."
- §5 concept: **Team Assignment** = the side to which a player is assigned for a particular match.

## Open inputs (flagged at intake — CLARIFICATION territory)

- Ranking/history inputs are Phase 5 territory (results, 3/1/0 points, player statistics). Phase 4 runs BEFORE any results exist: what strength inputs are actually available at MVP (none?), and what does the algorithm balance on when there is no history?
- Eligible players per §6.2 = the final participant snapshot of a match (post-kick-off) — or the live opt-in list? (Ownership: who proposes — admins? Which states of a match allow proposing?)
- Pairing/side-assignment penalties need history of previous assignments — none exists at first run (cold start).

## Standing constraints that govern this feature (from the plan + AGENTS.md)

- Spock is the sole test-authoring framework; the algorithm must be PURE and
  framework-independent (unit-testable, deterministic, data-driven tables; a stored
  random seed for reproducibility).
- Modulith conventions: one `adapter/api` export, flat package-private domain, public
  ports + `*DataValue` records, arch specs enforce structure; teamassignment may start
  inside `match` (planning decision).
- V1 extended in place; venue-zone config patterns; KickOffSlotRules precedent for
  framework-free domain values.
- Honest 400/409 conventions; JavaScript assumed app-wide (owner decision 2026-12-20,
  server stays authoritative); per-feature branch + PR delivery (owner convention,
  PR #8 precedent).
