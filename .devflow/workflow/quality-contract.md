# Quality Contract

Deterministic, portable evidence for software quality. DevFlow does **not** build a static
analyzer; it adapts project-configured commands.

## Result semantics

Every check returns one of:

| Value | Meaning | Effect |
|---|---|---|
| `PASS` | Ran and passed | Counts toward gates |
| `FAIL` | Ran and failed | Gate failure (if blocking) |
| `UNKNOWN` | Could not determine | **Never passes silently**; blocking ⇒ gate failure, else warning |
| `NOT_CONFIGURED` | No command/provider configured | Disclosed in every brief; allowed only under `limited_profile: true` |

Every result carries metadata: `provider`, `version`, `revision` (Git SHA), `scope`,
`timestamp` (TZ), `evidence_path`, `policy_id`. Results from different analyzers are never
assumed numerically comparable.

## The eight MVP measures

| # | Measure | Scope | Default handling |
|---|---|---|---|
| 1 | Build & test execution (incl. regression suite) | Per subtask; full suite at feature end | Mandatory configured checks must pass |
| 2 | Business Behavior Coverage | Approved scenarios via module public APIs | 100% approved scenarios linked to passing tests |
| 3 | Maintainability findings | New issues in changed code | New configured blocking violations fail; others warn |
| 4 | Architecture compliance | New violations of executable project rules | Zero new blocking violations; legacy baseline tracked |
| 5 | Security findings | New High/Critical configured findings | Blocking when scanner configured; approved exceptions recorded |
| 6 | Reliability findings | New High/Critical configured findings | Blocking when analyzer/rules configured |
| 7 | Code duplication | **Feature level only** | Optional, informational |
| 8 | Feature Delivery Time | Feature level | Informational; start → human `Mark as Done`, calendar time |

## Behavior Verification Manifest

Planning drafts scenario entries; owner approval freezes them. Each scenario: stable ID
(`BV-001…`), description, public API boundary, inputs, observable outputs, criticality,
linked tests. **A tagged test name is not proof**: review verifies assertions meaningfully
check the requirement. Module-facing black-box tests should survive internal refactoring.
Implementation may add scenarios; deleting/weakening approved ones reopens plan approval.

## Focused unit tests

Implementation may add unit tests for complex domain invariants. No coverage/count quotas.
All configured tests that exist must pass. No mutation-testing mandate in MVP.

## Baseline rule

Capture existing analyzer findings against a known Git base revision before measuring
"new" violations. Where exact attribution is impossible, report `UNKNOWN` or route to owner
review. **Never claim zero new violations without evidence.**

## Adapter strategy

Generic command-based output adapter first (parse configured command output); SonarQube,
ArchUnit/Modulith (via project test commands), security/reliability scanners as available.
Record provider names + versions. Out of MVP scope: rework rate, escaped-defect rate,
mutation score, automated complexity comparison.

## Canonical `linked_tests` id format

Scenario `linked_tests` entries MUST use: `<test-path>::<TestClass>::<test_method>`
(e.g. `tests/test_sample_shop.py::TestCartDiscountCodes::test_BV002_unknown_code_rejected`).
Dotted Python paths are **not** valid ids. The unittest `-v` output maps to ids as
`test_method (module.Class) ... ok` → `<discovered-path>::<Class>::<test_method>`;
coverage checkers must resolve ids through this mapping (proven necessary in RUN-20261208-006,
where an implementer used dotted paths and an ad-hoc matcher failed).
