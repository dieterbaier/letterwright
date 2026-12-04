#!/usr/bin/env bash
# Publishes a result as the baseline on the branch resource-baseline
# (ADR-027, "Publisher" and "No older revision over a newer one").
#
# Usage: publish-baseline.sh <result.json>
# Run in a full clone of the repository, in the job baseline-publish of
# build.yml, only on main and only after `gate` succeeded.
#
# Writes only when the commit of the result descends from the commit of the
# current baseline and differs from it. Pushes only as a fast-forward; when the
# push is rejected, it fetches the branch and checks again.

set -euo pipefail

result=$(cd "$(dirname "${1:?result file missing}")" && pwd)/$(basename "$1")
branch=resource-baseline
remote=${REMOTE:-origin}
attempts=3

commit=$(jq -er '.context.commit' "$result")
git cat-file -e "$commit^{commit}" || { echo "commit $commit of the result is not in this clone" >&2; exit 1; }

work=$(mktemp -d)
trap 'git worktree remove --force "$work/tree" 2>/dev/null || true; rm -rf "$work"' EXIT

for attempt in $(seq 1 "$attempts"); do
  git worktree remove --force "$work/tree" 2>/dev/null || true

  # Exit code 2 of ls-remote: the branch does not exist. Anything else non-zero
  # is a technical error and ends the job.
  set +e
  git ls-remote --exit-code --heads "$remote" "$branch" > /dev/null
  status=$?
  set -e

  previous_key=null
  if [ "$status" -eq 0 ]; then
    git fetch --quiet "$remote" "+refs/heads/$branch:refs/remotes/$remote/$branch"
    tip=$(git rev-parse "refs/remotes/$remote/$branch")
    current=$(git show "$tip:baseline.json" | jq -er '.context.commit')
    if [ "$current" = "$commit" ]; then
      echo "The baseline already is $commit; nothing to publish."
      exit 0
    fi
    if ! git merge-base --is-ancestor "$current" "$commit"; then
      echo "The baseline $current is no ancestor of $commit; an older run does not overwrite it."
      exit 0
    fi
    previous_key=$(git show "$tip:baseline.json" | jq -c '.context.key')
    git worktree add --quiet --detach "$work/tree" "$tip"
  elif [ "$status" -eq 2 ]; then
    echo "No branch $branch yet: the first successful run publishes the baseline."
    git worktree add --quiet --detach "$work/tree" HEAD
    git -C "$work/tree" checkout --quiet --orphan "$branch-new"
    git -C "$work/tree" rm -rf --quiet .
  else
    echo "could not query $remote for $branch (exit $status)" >&2
    exit 1
  fi

  key=$(jq -c '.context.key' "$result")
  if [ "$previous_key" != null ] &&
     [ "$(jq -n --argjson a "$previous_key" --argjson b "$key" '$a == $b')" = false ]; then
    jq --argjson previous "$previous_key" \
      '. + {rebaselined: {previousKey: $previous,
        reason: "The comparability key in src/quality/resources/comparability.json changed."}}' \
      "$result" > "$work/tree/baseline.json"
  else
    jq 'del(.rebaselined)' "$result" > "$work/tree/baseline.json"
  fi

  git -C "$work/tree" add baseline.json
  git -C "$work/tree" \
    -c user.name="github-actions[bot]" \
    -c user.email="41898282+github-actions[bot]@users.noreply.github.com" \
    commit --quiet -m "Baseline of $commit (run $(jq -r '.context.runId' "$result"))"

  if git -C "$work/tree" push --quiet "$remote" "HEAD:refs/heads/$branch"; then
    echo "Published the baseline of $commit on $branch."
    exit 0
  fi
  echo "Push rejected (attempt $attempt of $attempts); fetching $branch and checking again."
done

echo "could not publish the baseline after $attempts attempts" >&2
exit 1
