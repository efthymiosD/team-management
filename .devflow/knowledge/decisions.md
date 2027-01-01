# Decisions log — team-management

Records owner decisions made through DevFlow runs. Supersede, never contradict-accumulate.

## 2026-12-31 / 2027-01-01 — FEAT-003 legacy onboarding import (RUN-2026-12-31-01, DONE)
- **Player identity = canonical phone** (`+<cc><digits>`, no spaces; `00`→`+`; country code
  required on import, single-add AND self-service forms; partial unique index). Duplicate
  phones are SKIPPED (count reported), never rejected; names are never identity (reused
  names allowed). Cross-team phone match → ATTACH the membership to the existing profile
  (unclaimed links untouched, no code). Owner confirmed: any valid country code.
- **Interactive duplicate resolution:** 409 + duplicates payload (normalized phone / kick-off
  + team + claimed flag) → UI warning → explicit accept (phones) or REPLACE/SKIP (matches,
  batch-level) → confirmed re-submit. No silent overwrites, no dead-end errors.
- **Per-team import lock:** one import at a time per team (players or matches);
  transactional advisory lock; 409 `IMPORT_IN_PROGRESS` otherwise.
- **Match import identity = team + kick-off instant** (fingerprint/hash/batchId retired);
  REPLACE = in-place UPDATE (kick-off backstop index); tournaments rejected (separate
  future endpoint); results stamp the open season (Season-1 restriction removed).
- **Old single legacy import removed end to end** (fixed dataset source/mapping, ledger,
  `LEGACY_IMPORT_*` codes); `HistoricalResultsApi` generalized, not removed; the opt-in
  private oracle reworked onto the new machinery (owner-authorized rework).
- **UI/JS policy:** server-rendered first, but JS allowed with care where it materially
  improves UX (never moving validation/domain logic client-side) — recorded in AGENTS.md.
- **Import UI shows the onboarding order** (1. players → 2. past matches) per owner.
- Placement/naming: import façades on `adapter/api` only; `importHistoricalMatches` renamed
  per owner (placement rationale in javadoc).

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
