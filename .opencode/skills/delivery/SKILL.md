---
metadata:
  opencode/autoinvoke: false
id: delivery
version: 1.0.0
name: Delivery
description: Delivery-mode execution (none | auto-pr | full-auto) under the operation-safety protocol.
capabilities: []
applicable_stages: [WAITING_COMMIT, FINAL_VERIFYING]
required_project_tools: [git]
---

# Delivery

Execute the configured delivery mode (`core/workflow-policy.md` §Delivery). Default is
`none`: this skill then does nothing except confirm the stop point.

## Modes

1. **none (default):** stop before any automatic commit. Owner reviews/edits, reruns
   affected checks if they edited, commits, then says `Next` separately.
2. **auto-pr:** at the subtask checkpoint: commit (message per repo convention), push,
   open a subtask-level PR/MR with a *very short* summary + things to note. Wait for the
   branch to be integrated before starting a dependent subtask.
3. **full-auto:** additionally merge when the remote host reports merge allowed after
   required CI — **never bypassing host-enforced branch protection**. If the host requires
   reviews/approvals, wait or escalate. Full-auto must not be enabled until DV-16/17
   kill-test reliability is demonstrated.

## Branch strategy (sequential PRs)

- Branch each subtask from the latest integrated target branch; wait for merge of
  subtask N before branching dependent N+1.
- Verify remote head SHA before any merge; never force-push; never merge to a protected
  branch against host policy.

## Operation-safety protocol (mandatory)

Before commit/push/PR/merge: record `pending_operation = {intent_id, op, target,
expected_head}` in `state.json`; execute; record the result; clear the field. On resume
with a pending operation: verify against actual Git/remote state; retry only if provably
not executed; if uncertain, **block and ask the owner**. This is a protocol, not an
atomic transaction — validate with kill tests before claiming unattended safety.
