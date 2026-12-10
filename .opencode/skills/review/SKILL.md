---
metadata:
  opencode/autoinvoke: false
id: review
version: 1.0.0
name: Review
description: Default diff review (correctness, regressions, conventions, test quality).
capabilities: [backend, frontend]
applicable_stages: [REVIEWING]
---

# Review

Default review step for every subtask diff (review skill by default; hybrid mode instead
invokes the independent Review subagent when configured risk criteria trigger).

## Workflow

1. Read the subtask diff (changed files + revision) and the subtask's acceptance criteria
   and BV-xx IDs.
2. Check in severity order:
   - **Correctness:** logic, boundaries, error paths.
   - **Regression risk:** existing callers/consumers of changed code.
   - **Scenario assertion quality:** linked tests meaningfully verify the approved
     observable outputs — not merely exercise the path.
   - **Conventions:** module boundaries, naming, patterns per discovery findings.
3. Output findings as `severity | file:line | finding | why it matters`.
4. Verdict: `APPROVE`, `FIX_FIRST` (blocking findings), or `ASK_OWNER` (contract/policy
   ambiguity).

## Rules

- Read-only: findings, not edits. No praise, no diff restatement.
- Weak assertions on approved scenarios are **blocking**.
- Substantive new scope discovered during review is not a finding to fix inline — it is
  `ASK_OWNER` (possible plan change).
