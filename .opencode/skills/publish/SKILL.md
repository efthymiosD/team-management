---
metadata:
  opencode/autoinvoke: false
id: publish
version: 1.0.0
name: Publish
description: Optional publication to approved targets; draft → owner approval → publish → verify URL.
capabilities: []
applicable_stages: [DONE]
---

# Publish

Optional publication of reports/documentation to external targets (e.g. Confluence,
GitHub pages/wiki). Disabled by default (`publishing.enabled: false`).

## Workflow

1. Confirm `publishing.enabled: true` in `.devflow/config.yaml` and that the target is an
   approved integration. No target ⇒ stop.
2. Produce the **draft** for the target's format.
3. Refine with the owner until they explicitly approve **final content and destination**.
4. Record `approvals.publish = {target, content_hash, timestamp}`.
5. Publish via the approved integration only.
6. Verify: fetch/check the published URL and record it in the run artifacts. Any content
   change after approval requires reapproval before republishing.

## Rules

- Never publish in the default path; publishing always follows draft → approval → publish
  → verify.
- The publish operation follows the operation-safety protocol (intent record before
  execution; on uncertainty, stop and ask).
- Credentials come from `.devflow/local/` or the environment — never committed, never
  logged.
