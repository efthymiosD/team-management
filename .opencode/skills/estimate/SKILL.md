---
metadata:
  opencode/autoinvoke: false
id: estimate
version: 1.0.0
name: Estimate
description: Feature-level effort estimate with explicit assumptions and uncertainty.
---

# Estimate

Use in `PLANNING` after the draft subtask breakdown exists.

## Workflow

1. Base the estimate on the draft subtasks (ST-…), their affected modules, and discovery
   complexity notes — not on gut feeling or line counts.
2. Express as a range with uncertainty (e.g. "2–4 focused working sessions, medium
   confidence") and name the dominant uncertainty drivers.
3. List explicit assumptions: environment ready, no hidden integration work, data
   available, review turnaround excluded, etc.
4. State what is excluded from scope (already in the plan; restate briefly).
5. Deliver 3–6 lines total inside the plan's Estimate section. No false precision, no
   person-days theater, no cross-feature comparisons.

## Rules

- The estimate is informational for the owner's approval decision; it gates nothing and
  is never reported as a commitment.
- If the feature is too large to estimate coherently (e.g. >10 subtasks), say so and
  recommend splitting the feature.
