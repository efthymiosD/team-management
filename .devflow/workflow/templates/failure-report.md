# Failure Report — {{feature_id}} / {{task_id}}

**Stage:** {{stage}} · **State:** BLOCKED · **Retry:** {{retry_count}}/{{max_corrections}} (exhausted)

## What failed
{{concise_diagnosis}}

## Attempts
| # | Approach | Result | Evidence |
|---|----------|--------|----------|
| 1 | … | FAIL | artifacts/attempt-1-*.log |
| 2 | … (new diagnosis) | FAIL | artifacts/attempt-2-*.log |

## Preserved evidence
- logs and outputs: runs/{{run_id}}/artifacts/
- Git state: branch {{branch}} @ {{head}} · dirty={{dirty}}

## Why DevFlow stopped
{{gate_blocked | retry_exhausted | uncertainty_requires_human}}

## Owner options
1. Provide a fix direction and resume.
2. Adjust scope/plan (requires re-approval if approved artifacts change).
3. Pause or abandon the run.
