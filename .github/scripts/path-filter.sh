#!/usr/bin/env bash
# Decides whether a workflow has to run its jobs for the changes of an event
# (ADR-029, "Path filter on main and for the documentation").
#
# Usage: path-filter.sh <path list>
#
# The path list has one rule per line:
#   + <pattern>            the path is an input: run
#   - <pattern>  # reason  the path is known to be irrelevant, with a reason
# Patterns are bash patterns matched against the whole path; `*` also matches
# `/`. Blank lines and lines starting with `#` are ignored.
#
# The filter fails closed:
#   * a path that matches no rule runs everything;
#   * a missing, null or non-ancestor base commit of a push runs everything;
#   * workflow_dispatch and any other event run everything;
#   * a technical error of the comparison exits non-zero, so the job fails.
# Only a change whose paths are all on the list of irrelevant paths skips.
#
# Environment (set by the workflow):
#   EVENT_NAME   github.event_name
#   BASE_SHA     pull_request: github.event.pull_request.base.sha
#   BEFORE_SHA   push: github.event.before
#   HEAD_SHA     the commit under test
#   GITHUB_OUTPUT, GITHUB_STEP_SUMMARY  optional; stdout otherwise
#
# Output: run=true or run=false.

set -euo pipefail

list=${1:?path list missing}
[ -r "$list" ] || { echo "path list not readable: $list" >&2; exit 2; }

output=${GITHUB_OUTPUT:-/dev/stdout}
summary=${GITHUB_STEP_SUMMARY:-/dev/stderr}
null_sha=0000000000000000000000000000000000000000

decide() {
  echo "run=$1" >> "$output"
  {
    echo "### Path filter: $(basename "$list")"
    echo
    echo "Decision: **run=$1**. $2"
  } >> "$summary"
  exit 0
}

relevant=()
irrelevant=()
while IFS= read -r line || [ -n "$line" ]; do
  line=${line%%#*}
  line=$(printf '%s' "$line" | sed 's/[[:space:]]*$//')
  [ -z "$line" ] && continue
  kind=${line:0:1}
  pattern=$(printf '%s' "${line:1}" | sed 's/^[[:space:]]*//')
  case "$kind" in
    +) relevant+=("$pattern") ;;
    -) irrelevant+=("$pattern") ;;
    *) echo "invalid rule in $list: $line" >&2; exit 2 ;;
  esac
done < "$list"

head=${HEAD_SHA:?HEAD_SHA missing}

case "${EVENT_NAME:?EVENT_NAME missing}" in
  pull_request)
    base=$(git merge-base "${BASE_SHA:?BASE_SHA missing}" "$head")
    ;;
  push)
    before=${BEFORE_SHA:-}
    if [ -z "$before" ] || [ "$before" = "$null_sha" ]; then
      decide true "The push has no base commit."
    fi
    if ! git cat-file -e "$before^{commit}" 2>/dev/null; then
      decide true "The base commit $before of the push is not available."
    fi
    if ! git merge-base --is-ancestor "$before" "$head"; then
      decide true "The base commit $before is no ancestor of $head, for example after a force push."
    fi
    base=$before
    ;;
  *)
    decide true "Event $EVENT_NAME runs everything."
    ;;
esac

changes=$(git diff --name-status -M "$base" "$head")

matches() {
  local path=$1; shift
  local pattern
  for pattern in "$@"; do
    # shellcheck disable=SC2053 # the pattern is meant to be a glob
    [[ $path == $pattern ]] && return 0
  done
  return 1
}

paths=()
while IFS=$'\t' read -r status first second; do
  [ -z "${status:-}" ] && continue
  paths+=("$first")
  [ -n "${second:-}" ] && paths+=("$second")
done <<< "$changes"

if [ ${#paths[@]} -eq 0 ]; then
  decide false "No path changed between $base and $head."
fi

for path in "${paths[@]}"; do
  if [ ${#relevant[@]} -gt 0 ] && matches "$path" "${relevant[@]}"; then
    decide true "Input changed: \`$path\`."
  fi
done
for path in "${paths[@]}"; do
  if [ ${#irrelevant[@]} -eq 0 ] || ! matches "$path" "${irrelevant[@]}"; then
    decide true "Path in no group, so everything runs: \`$path\`."
  fi
done
decide false "All ${#paths[@]} changed paths are on the list of irrelevant paths."
