---
metadata:
  opencode/autoinvoke: false
id: frontend
version: 1.0.0
name: Frontend
description: Capability skill for frontend implementation tasks (UI, state, styling).
capabilities: [frontend]
applicable_stages: [IMPLEMENTING]
---

# Frontend Capability

Apply when implementing a frontend subtask. Honor the approved design when one exists.

## Implementation rules

1. Implement against the **approved** mockups/design spec; deviations require an explicit
   note in the subtask report (silently diverging is a defect).
2. Reuse existing components/styling system first; a new component needs a reason recorded
   in the report.
3. Component boundaries: presentational vs stateful per the codebase's existing pattern;
   no new global state without justification.
4. Accessibility floor: semantic elements, labels on inputs, keyboard operability, focus
   order, contrast per the design spec's a11y notes.
5. All user-visible strings via the codebase's i18n/l10n mechanism if one exists.
6. Error/empty/loading states exist for every data-driven surface touched.

## Verification requirements (add to the subtask's gates)

- Configured `build` and `test` commands must pass.
- BV-xx scenarios for UI behavior are tested at the component/public-interface boundary
  the project uses (testing-library style interactions, not snapshot-only).
- Visual approval belongs to the owner at feature acceptance; the subtask gate is
  behavior, not pixels.
