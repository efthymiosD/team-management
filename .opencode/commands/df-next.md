---
description: Explicit owner progression — advance past the current subtask (usage: /df-next after commit)
---

Owner progression event for the active DevFlow run.

1. Read the run state and current stage.
2. In manual mode, `/df-next` from `WAITING_NEXT` advances to the next subtask.
   Before advancing: verify the owner's commit actually happened (Git head changed, tree
   clean or intentionally dirty), rerun affected checks if the owner edited code after
   verification, and confirm the subtask acceptance is recorded.
3. If the last subtask is accepted and committed, transition to `FINAL_VERIFYING`
   (integrated build, full configured suite, all mandatory gates).
4. If acceptance is missing, do not advance — state exactly what is outstanding.
5. Update `state.json` with the transition and timestamp (with timezone).

`/df-next` is an explicit owner action; never infer or self-issue it.
