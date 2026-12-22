# Feature Report — {{feature_id}}

**Closed:** {{done_timestamp}} (human `Mark as Done`)
**Feature Delivery Time:** {{duration}} ({{start_ts}} → {{done_ts}}, pauses included)

## Outcome
{{short_outcome_paragraph}}

## Totals (final integrated revision {{head}})
| Metric | Value |
|--------|-------|
| Subtasks | {{n}} (ST-01…ST-{{n}}) |
| Approved scenarios | {{passed}}/{{total}} PASS |
| Build/tests | PASS (full suite, {{n}} tests) |
| New blocking findings | {{n}} |
| Baseline vs final (duplication/analysis, if configured) | {{baseline}} → {{final}} |

## Quality evidence
- Baseline revision: {{base_sha}} · evidence: runs/{{run_id}}/artifacts/
- Disclosed NOT_CONFIGURED checks: {{list}}

## Decisions log (feature scope)
{{decisions_or_link}}
