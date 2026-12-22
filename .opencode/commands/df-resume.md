---
description: Resume the active DevFlow run in this (possibly brand-new) session. Usage: /df-resume [RUN-ID]
---

Resume a DevFlow run from files only — this session has no prior conversation memory.

1. Read `.devflow/config.yaml` and the run state (`.devflow/runs/<RUN-ID>/state.json`,
   or `runs/index.json` to locate the active run): $ARGUMENTS
2. Reconcile reality before anything else:
   - Git branch / head / dirty state vs the recorded values;
   - any `pending_operation` vs actual Git/remote state (verify whether it already
     happened; retry only if provably not executed; block if uncertain);
   - artifacts referenced by the current stage exist and are consistent;
   - retry counts vs policy.
   Any mismatch ⇒ set BLOCKED and present a reconciliation summary; do not overwrite
   anything silently.
3. Present a short state summary (stage, subtask, pending decisions) and **require owner
   confirmation before progressing**. Then continue the workflow per
   `.devflow/workflow/orchestrator.md` and `states.md`.
4. Automatic continuation is permitted only when all reconciliation checks pass cleanly;
   otherwise manual-only.
