# Approval Rules

What requires explicit owner approval, how it is recorded, and what can never be automated.

## Approval matrix

| Decision | Required? | Recorded as | Configurable? |
|---|---|---|---|
| Plan (requirements, tasks, manifest, assumptions, design if applicable) | **Always** | `approvals.plan: {artifact, sha256, timestamp, decision}` | ❌ never |
| UI/UX design (when `ui_design: required`) | Always | `approvals.design: {mockup_paths, sha256, timestamp}` | ❌ when applicable |
| Subtask acceptance | manual (default) / automatic (`autonomous`) | `approvals.subtasks[ST-xx]` | ✅ `approval.subtask` |
| Commit | owner (default) / auto per delivery mode | `git` + delivery records | ✅ `delivery` |
| Feature closure (`Mark as Done`) | **Always human** | `approvals.done: {timestamp}` | ❌ never |
| Publishing | Always | `approvals.publish[target, content-hash]` | ❌ never |
| Feedback change set (per sync cycle) | Always, MVP | `approvals.feedback[cycle]: {proposed_changes_sha256, timestamp}` | ❌ never (MVP) |

## Protocol

1. **Pin the artifact.** Every approval request references exact artifact paths + content
   hashes. Re-review is required if artifacts changed since the last approval event.
2. **Record the event.** Approvals are appended to `runs/<RUN-ID>/approvals.json`
   (append-only) and mirrored in `state.json`.
3. **No implicit approvals.** Silence, a merge, green CI, or a commit is never an approval.
4. **No self-approval.** The Orchestrator and every subagent are structurally incapable of
   producing an approval event; only owner commands (`/df-next`, `/df-done`,
   explicit yes in chat) generate them.
5. **Weakening requires re-approval.** Changing an approved behavior scenario, deleting a
   subtask, or altering acceptance criteria reopens `WAITING_PLAN_APPROVAL`.
6. **Assumption acceptance is an approval.** Accepted assumptions are listed in the brief
   and individually acknowledged; unacknowledged blocking questions keep the run in
   `CLARIFICATION`.

## Autonomous mode guardrails

Even with `profile: autonomous`:
- planning approval, design approval, `Mark as Done`, and publishing remain owner-only;
- full-auto delivery additionally requires demonstrated DV-16/17 kill-test reliability
  (see docs/acceptance-tests.md DV-16/17) — until then the adapter refuses to enable it;
- host-enforced branch protection is always honored; uncertainty stops the run.
