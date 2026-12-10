---
metadata:
  opencode/autoinvoke: false
id: backend
version: 1.0.0
name: Backend
description: Capability skill for backend implementation tasks (API, domain, persistence).
capabilities: [backend]
applicable_stages: [IMPLEMENTING]
---

# Backend Capability

Apply when implementing a backend subtask. Stacks vary; these rules are stack-neutral.

## Implementation rules

1. Respect module boundaries discovered for the feature: dependencies point inward; new
   public API surface is deliberate, minimal, and documented at the boundary.
2. Domain logic stays in the domain layer — no business rules in controllers/transport,
   no transport concerns in domain entities.
3. Persistence/IO isolated behind interfaces the domain owns where the codebase already
   does this; follow the existing pattern rather than importing a new one.
4. Errors are explicit and typed where the codebase does so; never swallow or stringly-type
   them across module boundaries.
5. Migrations/config changes count as part of the subtask's affected modules — include
   them in tests and the report.
6. No secrets in code or logs; configuration via the existing mechanism.

## Verification requirements (add to the subtask's gates)

- Configured `build` and `test` commands must pass (`core/quality-contract.md`).
- Each assigned BV-xx scenario gets a black-box test at the module/public-API boundary.
- New blocking maintainability/architecture/security/reliability findings, per configured
  adapters, fail the subtask.
