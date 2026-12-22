---
metadata:
  opencode/autoinvoke: false
id: init-project
version: 1.0.0
name: Init Project
description: One-time lightweight DevFlow onboarding for a project; auto-discovers tooling and asks only necessary questions.
---

# Init Project

Use when `/df-start` (or any DevFlow command) finds no `.devflow/config.yaml`.

## Workflow

1. Inspect the repository yourself first: README, manifests (`package.json`, `pom.xml`,
   `build.gradle*`, `pyproject.toml`, `Cargo.toml`, `go.mod`, …), CI files, existing
   `AGENTS.md`/`CLAUDE.md`, directory layout, and `.devflow/` contents.
2. Derive where practical: language(s), build command, test command, architecture rule
   files (e.g. ArchUnit tests, module boundaries). Never invent commands — only adopt
   what the repo evidence supports.
3. Ask the owner **only** what discovery could not answer, via `Quick Setup` (defaults) or
   `Custom`. Offer `Autonomous` as an explicit preset. Do not ask about models/providers —
   inherit harness defaults (post-MVP feature).
4. Write `.devflow/config.yaml` from `templates/project-config.yaml` with the discovered
   values; disclose any quality check left `NOT_CONFIGURED` due to missing tooling.
5. Create `knowledge/` (memory.md, architecture.md, decisions.md), `specs/`, `runs/`,
   `local/` as needed; ensure `.gitignore` covers `local/` and `runs/`.
6. If an `AGENTS.md` pointer section is missing, offer to append the standard DevFlow
   pointer. **Never overwrite existing AGENTS.md/CLAUDE.md content.**
7. **Git provider + feedback onboarding (Git Provider & MR/PR Feedback Loop, v1.1)** — when `git.feedback.enabled`:
   - Inspect configured remotes and propose `git.provider` (`auto`). Ask the developer to
     confirm ambiguous custom hosts, multiple remotes, or mismatched configuration; do
     not treat a remote as definitive for self-hosted/mirrored repositories.
   - Validate adapter availability and authentication (`gh`/`glab` or configured API
     credentials) **without printing tokens**; MCP is not required.
   - Perform a **non-destructive capability check** against the selected repository and
     host: read access to repository metadata and a selected/discoverable MR/PR,
     including general notes, inline discussions/review comments, and review status.
     Empty repo / no MR/PR ⇒ `NOT_YET_TESTABLE`, never a false success.
   - Check write capabilities only for the configured delivery mode (manual mode needs
     comment-reading only). Avoid creating test requests/comments/commits; if an
     operation cannot be checked without mutation, report `UNVERIFIED` and require a
     real-operation smoke test later.
   - Report per-operation statuses: `READY | LIMITED | NOT_AUTHENTICATED | FORBIDDEN |
     UNVERIFIED | NOT_YET_TESTABLE`, with remediation. Never leak credentials or token
     scopes; never silently fall back to another identity.
   - If provider access is unavailable: continue local-only onboarding, clearly disable
     provider-dependent commands (`/df-sync-feedback`), and offer revalidation on
     demand after permissions change.
8. Report what was auto-discovered vs asked, and stop — no feature work in this skill.
