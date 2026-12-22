# Feature Plan — {{feature_id}} (version {{plan_version}})

Approved by owner on {{approval_timestamp}} against sha256:{{plan_hash}}.

## 1. Source specification
- Path: {{spec_path}} · sha256:{{spec_hash}}
- Requirements: REQ-01 … REQ-{{n}} (list verbatim or by reference)

## 2. Discovery findings
- Relevant modules/boundaries:
- Conventions that constrain this feature:

## 3. Open questions
| ID | Question | Resolution |
|----|----------|------------|
| OQ-1 | … | Resolved: … / **Accepted assumption (owner ack: {{ts}})** |

## 4. Architecture decision
- Decision: …
- Alternatives rejected and why: …

## 5. Subtasks (sequential)
| ID | Title | Depends on | Affected modules | Acceptance criteria | Scenario IDs |
|----|-------|------------|------------------|---------------------|--------------|
| ST-01 | … | — | … | … | BV-001 |

## 6. Behavior Verification Manifest
Stored at {{manifest_path}} (sha256:{{manifest_hash}}). Approved scenarios are frozen;
weakening or deleting any requires re-approval (plan approval reopens).

## 7. Test & quality strategy
- Black-box module/public-API tests for: BV-…
- Focused unit tests for complex invariants: …
- Configured gates: {{blocking_checks}}; disclosed NOT_CONFIGURED: {{optional_checks}}

## 8. Estimate
- Feature estimate: {{estimate}} ({{uncertainty}})
- Assumptions: …
- Excluded from scope: …

## 9. Design (if ui_design: required)
- Mockups: {{mockup_paths}}
- Design approval: owner approved on {{design_approval_ts}}
