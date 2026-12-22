# Subtask Report — {{feature_id}} / {{task_id}}

**Status:** {{status}} · **Stage:** {{stage}} · **Retry:** {{retry_count}}/{{max_corrections}}

**What changed:** {{one_or_two_sentences}}

**Key technical decisions:**
- {{decision}} ({{why}})

**Changed files:** {{n}} files — {{paths_or_link}}

**Approved scenarios:** {{passed}}/{{total}} PASS ({{scenario_ids}})
{{! missing or failing scenarios listed explicitly}}

**Build & tests (configured):**
| Check | Result | Evidence |
|-------|--------|----------|
| build | PASS | runs/{{run_id}}/artifacts/build-{{ts}}.log |
| tests | PASS ({{n}} tests) | runs/{{run_id}}/artifacts/test-{{ts}}.log |
| {{optional_check}} | NOT_CONFIGURED (disclosed) | — |

**New blocking findings:** {{none_or_list}}
**Warnings:** {{list_or_none}}

**Git:** branch {{branch}} @ {{head}} · dirty={{dirty}}

**Requested owner action:** {{accept_and_commit | request_changes | decide}}
Full evidence: runs/{{run_id}}/artifacts/
