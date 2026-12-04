#!/usr/bin/env bash
# Reads the comments and the label accepted-regression of a pull request at
# run time, not from the event payload, which is stale on a re-run (ADR-029,
# option L1). Writes the input of collectApprovals in src/approval.mjs.
#
# Usage: fetch-approvals.sh <out.json>
# Environment: GH_TOKEN, GITHUB_REPOSITORY, PR_NUMBER, HEAD_SHA, OWNER
# Any failed query exits non-zero, so the verdict fails instead of judging
# without approvals.

set -euo pipefail

out=${1:?output file missing}
repo=${GITHUB_REPOSITORY:?}
pr=${PR_NUMBER:?}
head=${HEAD_SHA:?}
owner=${OWNER:?}
label=accepted-regression

comments=$(gh api --paginate "repos/$repo/issues/$pr/comments" \
  --jq '.[] | {author: .user.login, body: .body}' | jq -s .)
labels=$(gh api --paginate "repos/$repo/issues/$pr/labels" --jq '.[].name')

present=false
actor=""
permission=""
if printf '%s\n' "$labels" | grep -qx "$label"; then
  present=true
  actor=$(gh api --paginate "repos/$repo/issues/$pr/events" \
    --jq ".[] | select(.event == \"labeled\" and .label.name == \"$label\") | .actor.login")
  actor=$(printf '%s\n' "$actor" | sed '/^$/d' | tail -n 1)
  if [ -n "$actor" ]; then
    permission=$(gh api "repos/$repo/collaborators/$actor/permission" --jq .permission)
  fi
fi

jq -n \
  --arg owner "$owner" \
  --arg head "$head" \
  --argjson comments "$comments" \
  --argjson present "$present" \
  --arg actor "$actor" \
  --arg permission "$permission" \
  '{owner: $owner, head: $head, comments: $comments,
    label: {present: $present, actor: $actor, permission: $permission}}' > "$out"
