---
metadata:
  opencode/autoinvoke: false
id: feature-documentation
version: 1.0.0
name: Feature Documentation
description: Optional feature documentation; game-content documentation when the project enables it.
capabilities: []
applicable_stages: [AWAITING_FEATURE_ACCEPTANCE]
---

# Feature Documentation

Optional. Only when the project config or owner enables documentation for this feature.

## Workflow

1. Confirm the owner wants documentation for this feature and identify the target
   location (repo docs directory, `.devflow/specs/`, or project-specific docs tree).
2. Draft feature documentation from persisted artifacts: purpose, user-visible behavior
   (from the approved manifest), architecture notes (from the plan's decisions), and
   operational notes (config, migrations) as applicable.
3. **Game content:** if the project enables game-content documentation, also record
   content data (entities, balances, narrative elements) introduced by the feature,
   in the project's existing content-doc format.
4. Route the draft through owner review before it is committed like any other change.

## Rules

- Documentation reflects what shipped (final integrated revision), not what was planned.
- No documentation is published or committed without the normal approval flow; this skill
  creates drafts only.
- Do not duplicate the feature report; link to it for metrics and evidence.
