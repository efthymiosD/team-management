---
metadata:
  opencode/autoinvoke: false
id: reporting
version: 1.0.0
name: Reporting
description: Subtask briefs, feature technical report, optional product brief.
capabilities: []
applicable_stages: [WAITING_SUBTASK_APPROVAL, AWAITING_FEATURE_ACCEPTANCE, DONE]
---

# Reporting

Produce the owner-facing documents from templates (`core/templates/`).

## Reports

1. **Subtask Completion Brief (mandatory, per subtask):** template
   `task-report.md`. Scannable in 30–60 seconds: outcome, design changes, affected
   modules, verified BV-xx `passed/total`, build/tests results, blocking findings,
   warnings, Git revision/dirty state, requested owner action. Raw logs stay as artifact
   paths — never inline walls of text.
2. **Feature Technical Completion Report (mandatory at close):** template
   `feature-report.md`, totals from the final integrated revision, quality
   baseline/final where available, total elapsed Feature Delivery Time (start → human
   `Mark as Done`, pauses included).
3. **Product Brief (optional, feature level only, never per subtask):** ≤10 lines,
   owner must have opted in.
4. **Failure Report:** template `failure-report.md` on retry exhaustion or gate block.

## Rules

- Numbers come from persisted artifacts, not memory or the chat.
- Elapsed time uses stored timestamps with timezone; format minutes/hours/days; no
  business-day math; no inter-feature productivity comparisons.
- Missing data is reported as missing (or `UNKNOWN`/`NOT_CONFIGURED`), never invented.
