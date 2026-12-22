# States

The DevFlow run state machine. Runtime values are persisted in
`.devflow/runs/<RUN-ID>/state.json` (`stage`, `task_id`, timestamps).

## Stage graph

```text
NEW
 └→ DISCOVERY → CLARIFICATION → PLANNING → WAITING_PLAN_APPROVAL
      (UI design substage when ui_design: required:
        PLANNING → DESIGNING → WAITING_DESIGN_APPROVAL → PLANNING)
 └→ APPROVED ⇄ (loop per subtask) ⇄ IMPLEMENTING → REVIEWING → VERIFYING
        → WAITING_SUBTASK_APPROVAL → WAITING_COMMIT → WAITING_NEXT
        → IMPLEMENTING (next) | FINAL_VERIFYING
 └→ FINAL_VERIFYING → AWAITING_FEATURE_ACCEPTANCE → DONE
```

Auxiliary states may be entered from any active stage: `BLOCKED`, `PAUSED`, `FAILED`.
Exiting them always returns to the exact prior stage recorded in `state.json`.

## Definitions

| Stage | Meaning | Owner action expected |
|---|---|---|
| `NEW` | Run created; spec reference stored | — |
| `DISCOVERY` | Skill-driven codebase/convention inspection | — |
| `CLARIFICATION` | Grilling on ambiguities | Answers; may accept assumptions |
| `PLANNING` | Planning subagent drafts plan + manifest | — |
| `DESIGNING` | UI/UX mockups + design spec | Approve/refine design |
| `WAITING_PLAN_APPROVAL` | Planning Approval Brief ready | **Approve exact version/hash** (never bypassable) |
| `APPROVED` | Plan frozen; implementation may begin | — |
| `IMPLEMENTING` | One Implementation Agent on subtask ST-xx | — |
| `REVIEWING` | Review skill (or hybrid subagent) on the diff | — |
| `VERIFYING` | Build/tests/quality gates on the subtask | — |
| `WAITING_SUBTASK_APPROVAL` | Subtask Completion Brief ready | Accept / request changes |
| `WAITING_COMMIT` | Owner may review/refactor/commit | Commit (manual mode) |
| `WAITING_NEXT` | Committed; awaiting progression | Say `Next` |
| `FINAL_VERIFYING` | Integrated build + mandatory checks + full suite | — |
| `AWAITING_FEATURE_ACCEPTANCE` | Everything passed | Manual QA; **`Mark as Done`** |
| `DONE` | Closed; project knowledge may update | — |
| `BLOCKED` | Retry exhaustion, uncertainty, or gate block | Decide how to proceed |
| `PAUSED` | Explicit `/df-pause` | Resume via `/df-resume` |
| `FAILED` | Harness/tool error with no safe continuation | Re-run or repair |

## Valid transition rules

1. Transitions only forward along edges above; `BLOCKED`/`PAUSED`/`FAILED` return to the
   recorded prior stage.
2. `WAITING_PLAN_APPROVAL` is reachable only after CLARIFICATION (all blocking questions
   resolved or accepted) and, when applicable, design approval.
3. `IMPLEMENTING` requires an approved plan whose manifest covers the subtask's scenarios.
4. `WAITING_COMMIT` exists only under `progression/approval: manual`; in automatic profiles
   it is skipped by configuration, never by improvisation.
5. `DONE` is reachable **only** from `AWAITING_FEATURE_ACCEPTANCE` and **only** via a human
   `Mark as Done` (or `/df-done`). No automated path exists.
6. Every stage change updates `state.json` with: stage, task_id, timestamp (with timezone),
   and — before non-idempotent external operations — a pending-operation record (see
   `docs/workflow-contract.md` §5).

## Recovery mapping

On resume, reconcile in this order: (1) Git branch/head/dirty vs `state.json`; (2) pending
operation vs remote reality; (3) artifacts referenced by the stage; (4) retry counts. Any
mismatch ⇒ stop in `BLOCKED` with a reconciliation summary for the owner. Automatic
continuation only when all four reconcile cleanly.

## Feedback-cycle note (Git Provider & MR/PR Feedback Loop, v1.1)

MR/PR feedback sync does **not** add new states. A sync cycle runs inside the current
stage and, after owner approval of the proposed change set, approved feedback re-enters
the normal flow as implementation work: `IMPLEMENTING → REVIEWING → VERIFYING →
WAITING_SUBTASK_APPROVAL → …` for the affected change set. Unapproved proposals leave the
stage unchanged. Sync never merges and never produces `DONE`; closure stays human-only
regardless of review status.
