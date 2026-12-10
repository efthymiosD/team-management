---
metadata:
  opencode/autoinvoke: false
id: testing
version: 1.0.0
name: Testing
description: Deterministic test strategy; black-box scenario tests plus focused unit tests.
capabilities: [backend, frontend]
applicable_stages: [PLANNING, IMPLEMENTING, VERIFYING, FINAL_VERIFYING]
---

# Testing

Deterministic testing rules for planning and implementation. No coverage or test-count
quotas; no mutation-testing mandate in MVP.

## Test strategy

1. **Scenario tests (mandatory):** every approved BV-xx gets a black-box test at the
   module/public-API boundary named to link it (`test_BV-001_…`), asserting the approved
   **observable outputs**. Assertions must meaningfully check the requirement — a weak
   assertion on a tagged test is a review-blocking defect.
2. **Focused unit tests (valuable, optional):** complex domain calculations/invariants
   deserve direct unit tests; trivial glue does not.
3. **Regression:** the full configured suite must pass at feature end; relevant suites
   after each subtask.
4. **Determinism:** no wall-clock/network randomness without the codebase's existing
   fakes/fixtures patterns; tests must be repeatable locally and offline where practical.

## Rules

- Tests live where the codebase's conventions put them; follow, don't invent.
- Approved scenarios are frozen: implementation may add tests/scenarios but never delete
  or weaken approved ones (reopens plan approval).
- If a scenario cannot be tested at its approved boundary, stop and report a manifest
  defect instead of substituting a weaker test.
- Never weaken assertions or delete tests to make a gate pass — that is fabrication and
  must be reported as a blocked retry instead.
