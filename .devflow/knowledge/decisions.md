# Decisions log — team-management

Records owner decisions made through DevFlow runs. Supersede, never contradict-accumulate.

## 2026-12-31 — planning throughput (owner-directed)
- Planning rounds spawn MULTIPLE read-only agents in parallel (independent grounding areas:
  backend seams, UI seams, spec/test fallout, data model); ONE planner synthesizes the
  pre-grounded findings into plan/manifest/brief. Recorded in project AGENTS.md
  (DevFlow section). Exactly one active implementation agent stays (sequential subtasks,
  no parallel worktrees). Kick off the parallel explorers as soon as a planning round is
  authorized — do not run grounding sequentially.

## 2026-12-11 — init-project onboarding (owner-confirmed)
- Profile: `developer-controlled` (manual subtask accept/commit/progression; delivery `none`
  — aligns with the AGENTS.md "go-live" delivery gate).
- Review mode: `skill-only` (no hybrid reviewer subagent by default).
- Git provider: GitHub (`gh` CLI, remote `origin`), feedback sync manual (`/df-sync-feedback`).
