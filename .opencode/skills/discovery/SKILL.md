---
metadata:
  opencode/autoinvoke: false
id: discovery
version: 1.0.0
name: Discovery
description: On-demand codebase and conventions inspection for a feature specification.
---

# Discovery

Use in `DISCOVERY` (and on demand during `PLANNING`) for the active feature spec.

## Workflow

1. Map the code areas the spec touches: locate modules, public APIs, data models, and
   existing tests that will be affected or reused.
2. Extract the conventions that constrain implementation: naming, structure, error
   handling, DI patterns, UI component patterns, test layout, lint/format commands.
3. Identify architecture boundaries and rules (module interfaces, layering tests,
   generated code that must not be hand-edited).
4. Note reusable assets: existing components/utilities the feature should reuse instead
   of duplicating.
5. Record findings as a compact discovery note for the planner: affected modules with
   paths, boundaries, conventions, reusable assets, and risks (legacy coupling, missing
   test coverage in touched areas).

## Rules

- Read-only. Findings cite file paths.
- Do not propose design or tasks here — that is the planner's job.
- If the spec's area cannot be located in the codebase, say so explicitly (this is a
  blocking finding for planning, e.g. greenfield feature).
