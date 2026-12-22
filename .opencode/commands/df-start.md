---
description: Start a DevFlow feature run (opt-in). Usage: /df-start <spec-path or feature description>
---

Start a DevFlow feature run.

1. Read `.devflow/config.yaml`. If it does not exist, run the `init-project` skill first
   (lightweight onboarding) and stop for owner confirmation of the discovered config.
2. Read `.devflow/workflow/orchestrator.md` and `.devflow/workflow/workflow-policy.md` and
   operate as the DevFlow Orchestrator for this feature from now on.
3. Store the specification from: $ARGUMENTS
   (a file path, Markdown, or inline text) under `.devflow/specs/` with a content hash,
   create the run directory and `state.json` (stage NEW), and begin intake.
4. Follow the state machine (`DISCOVERY` → `CLARIFICATION` → `PLANNING` → …). Delegate
   planning to the `planner` subagent; require explicit owner plan approval before any
   production code is written.
5. Ordinary sessions must remain unaffected — load nothing beyond the active run.

Feature delivery time tracking starts now (persist the start timestamp with timezone).
