# Feature specification — Phase 4: balanced team proposals (version 2)

> Supersedes version 1 (`.devflow/specs/phase-4-balanced-team-proposals.md`,
> sha256:154a9fed5fd5998213b36f24414074c83ec28a77f588d25755aeae3dc34c8e8b) per the
> owner's CLARIFICATION v1 (2026-12-22, `.devflow/runs/RUN-2026-12-22-01/artifacts/
> clarification-record-v1.md`, decisions D1–D8). Edits create a new version.

## Requirements (consolidated; v1 bullets carry, decisions resolved)

1. **Ranking input (D1, D5)**: implement the Soccerholics ranking system for the MVP as
   the balancer's strength input — per team. Rules verbatim in the companion
   `.devflow/specs/phase-4-soccerholics-ranking-rules.md` (authoritative; its §7
   regression checks are the acceptance oracle). Later extension with goals/assists/
   GK saves is explicitly future work.
2. **Results recording (D6)**: match admins enter the final score post-kick-off
   (nonnegative integers; duplicate participants across sides rejected; sides from the
   frozen participant snapshot); stats/ranks recalculate on result edits/deletions.
3. **Leaderboard (D7)**: per-team web leaderboard — rank, player, tier, points, win %,
   games; Top-20 view + full list; rules incl. tiers and the zero-games null rank/tier.
4. **Balancing (Phase 4 core)**: a pure/testable algorithm proposing two sides from the
   frozen post-kick-off participant snapshot; strength = the per-team Soccerholics rank/
   points; balance scoring by side-strength imbalance; pairing/side-assignment penalties
   from each team's own assignment history (cold start: inactive until history exists);
   stored random seed for reproducibility; deterministic, data-driven Spock tests
   (balance quality + edge cases); NO machine learning; no raw win rate as the sole
   measure (the rules doc's smoothed permille + points comparator is the input).
5. **Proposal lifecycle (D2, D3)**: admins propose → review → adjust (manual swaps) →
   finalize; the proposal AND the final assignment persist with enough input/output info
   to audit or reproduce (inputs: the snapshot roster + the seed + the algorithm's
   scores/penalties; outputs: the sides + the score). Headcounts that don't divide:
   bench the remainder as substitutes. Proposals only for sizes 10/12 (5 v 5 / 6 v 6);
   15/18 (tournament) get no proposals until tournaments ship.
6. **Module placement (D4)**: separate `teamassignment` Modulith module; consumes
   MatchApi/TeamApi sanctioned edges; ModularitySpec list gains it.
7. **Legacy import (D8)**: import the existing Soccerholics data (28 completed matches,
   32 players) as the baseline — idempotent by source row/dataset identity; derive stats
   from imported results; never replay imported history on top of imported totals.
8. **Standing constraints**: Spock-only tests (pure algorithm unit specs + black-box
   integration); V1 extended in place; honest 400/409; JavaScript assumed app-wide
   (server authoritative); per-feature branch + PR delivery; webui per the established
   patterns (venue-zone local times, i18n ×4 bundles, Aggregate-C card conventions).

## Source references

- Phase 4 + §6.3: PROJECT-PLAN.md (v1 spec carries the verbatim text).
- Ranking rules (authoritative): `phase-4-soccerholics-ranking-rules.md` (companion).
- Discovery: `.devflow/runs/RUN-2026-12-22-01/artifacts/discovery-note.md`.
