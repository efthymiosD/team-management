---
description: Human Mark as Done — the only way to close a DevFlow feature (owner action)
---

`Mark as Done` — explicit human feature closure. This command, invoked by the owner, IS
the human acceptance event. No other mechanism may close a feature.

1. Read the run state. Preconditions: stage is `AWAITING_FEATURE_ACCEPTANCE` (or
   `FINAL_VERIFYING` has passed and transition happened), integrated build and all
   mandatory checks PASS, all subtasks accepted.
2. If preconditions fail, state exactly what is missing and close nothing.
3. Record `approvals.done = {timestamp, run_id, feature_id}` (append-only), transition to
   `DONE`, and compute Feature Delivery Time from the persisted start timestamp (pauses
   included, minutes/hours/days).
4. Produce the Feature Technical Completion Report (`reporting` skill,
   `templates/feature-report.md`) and, if the owner opted in, the optional product brief.
5. Offer the optional post-closure steps: curated project knowledge update (supersede,
   don't accumulate), `feature-documentation` skill, `publish` skill — each only on
   owner request.
