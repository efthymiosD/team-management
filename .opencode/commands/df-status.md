---
description: Show the active DevFlow run's status (read-only)
---

Report DevFlow run status. Read-only: change nothing.

1. Read `.devflow/config.yaml` and the active run state
   (`.devflow/runs/<RUN-ID>/state.json` or `runs/index.json`).
2. Report concisely: run ID, feature, stage, current subtask, retry count, Git
   branch/head/dirty, any pending operation, approvals outstanding, and the next owner
   action expected.
3. If no active run exists, say exactly that and suggest `/df-start`.
Do not read feature histories of other runs; do not start or resume anything.
