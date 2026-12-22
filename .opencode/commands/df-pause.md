---
description: Pause the active DevFlow run (session may be discarded afterwards)
---

Pause the active DevFlow run.

1. Read the run state; ensure `state.json` reflects the true current stage and Git state.
2. Complete or safely park any in-flight step: if a non-idempotent operation is pending,
   resolve it first (verify/record or block) — pausing must not leave ambiguity.
3. Set `stage: PAUSED` recording `prior_stage`, write the checkpoint timestamp, and save a
   one-paragraph resume note (what was happening, what comes next) in the run directory.
4. Tell the owner the session can be discarded and that `/df-resume` restores the run
   in any new session from files alone.
