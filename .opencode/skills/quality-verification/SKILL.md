---
metadata:
  opencode/autoinvoke: false
id: quality-verification
version: 1.0.0
name: Quality Verification
description: Runs configured quality gates and produces result records with metadata.
capabilities: [backend, frontend]
applicable_stages: [VERIFYING, FINAL_VERIFYING]
---

# Quality Verification

Execute the configured gates per `core/quality-contract.md`. You run commands and record
results; you never edit code here.

## Workflow

1. Load `.devflow/config.yaml` → `verification.commands`, `blocking_checks`,
   `optional_checks`.
2. For each configured check, run its command and record a result:
   `PASS | FAIL | UNKNOWN | NOT_CONFIGURED` + metadata (provider, version, Git revision,
   scope, timestamp with TZ, evidence path, policy_id).
3. **Approved behavior coverage:** for the subtask (or whole feature at FINAL_VERIFYING),
   map each BV-xx to its linked test result. Missing/failing scenario ⇒ gate failure.
4. **Baseline discipline:** for analyzer-style checks, compare against the captured
   baseline (base revision) and report *new* findings; without a baseline report UNKNOWN —
   never claim zero new violations without evidence.
5. Write evidence to `runs/<RUN-ID>/artifacts/` (logs, raw output) and the result table
   into the subtask/feature report.
6. Disclosure: every `NOT_CONFIGURED` optional check appears in the report; under
   `limited_profile: true` that is acceptable and disclosed; a configured check returning
   `UNKNOWN` never passes silently.

## Rules

- Blocking check failure ⇒ subtask fails verification (retry flow, new diagnosis).
- Never modify code or tests to influence a result in this skill.
- Different analyzers' numbers are not comparable; report per provider.
