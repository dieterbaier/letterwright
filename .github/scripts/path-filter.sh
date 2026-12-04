#!/usr/bin/env bash
# Decides whether a workflow has to run its jobs for the changes of an event
# (ADR-029, "Path filter on main and for the documentation").
#
# Usage: path-filter.sh <path list>
#
# The path list has one rule per line:
#   + <pattern>                the path is an input of every group: run all
#   +<group>[,<group>] <pattern>  the path is an input of the named groups only
#   - <pattern>  # reason      the path is known to be irrelevant, with a reason
# Patterns are bash patterns matched against the whole path; `*` also matches
# `/`. Blank lines and lines starting with `#` are ignored. Group names are
# lower case letters, digits and hyphens.
#
# The filter fails closed:
#   * a path that matches no rule runs every group;
#   * a missing, null or non-ancestor base commit of a push runs every group;
#   * workflow_dispatch and any other event run every group;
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
# Output: run=true or run=false, true if any group runs, and for every group
# named in the list run_<group>=true or run_<group>=false.

set -euo pipefail

list=${1:?path list missing}
[ -r "$list" ] || { echo "path list not readable: $list" >&2; exit 2; }

output=${GITHUB_OUTPUT:-/dev/stdout}
summary=${GITHUB_STEP_SUMMARY:-/dev/stderr}
null_sha=0000000000000000000000000000000000000000

groups=()
rule_patterns=()
rule_groups=()
irrelevant=()

# Prints run=… and run_<group>=… and ends the script. $1 is "all", "none" or
# a space-separated list of the groups that run; $2 explains the decision.
decide() {
  local selection=$1 reason=$2 any=false group value
  [ "$selection" != none ] && any=true
  {
    echo "run=$any"
    for group in "${groups[@]+"${groups[@]}"}"; do
      value=false
      if [ "$selection" = all ] || [[ " $selection " == *" $group "* ]]; then
        value=true
      fi
      echo "run_$group=$value"
    done
  } >> "$output"
  {
    echo "### Path filter: $(basename "$list")"
    echo
    case "$selection" in
      all) echo "Decision: **run=true**, every group. $reason" ;;
      none) echo "Decision: **run=false**. $reason" ;;
      *) echo "Decision: **run=true** for the groups \`$selection\`. $reason" ;;
    esac
  } >> "$summary"
  exit 0
}

add_group() {
  local group
  for group in "${groups[@]+"${groups[@]}"}"; do
    [ "$group" = "$1" ] && return 0
  done
  groups+=("$1")
}

while IFS= read -r line || [ -n "$line" ]; do
  line=${line%%#*}
  line=$(printf '%s' "$line" | sed 's/[[:space:]]*$//')
  [ -z "$line" ] && continue
  kind=${line:0:1}
  rest=${line:1}
  spec=${rest%%[[:space:]]*}
  pattern=$(printf '%s' "${rest#"$spec"}" | sed 's/^[[:space:]]*//')
  [ -z "$pattern" ] && { echo "rule without pattern in $list: $line" >&2; exit 2; }
  case "$kind" in
    +)
      if [ -n "$spec" ]; then
        [[ $spec =~ ^[a-z0-9-]+(,[a-z0-9-]+)*$ ]] ||
          { echo "invalid group list in $list: $line" >&2; exit 2; }
        IFS=, read -r -a named <<< "$spec"
        for group in "${named[@]}"; do add_group "$group"; done
      fi
      rule_patterns+=("$pattern")
      rule_groups+=("${spec//,/ }")
      ;;
    -)
      [ -n "$spec" ] && { echo "irrelevant paths take no group in $list: $line" >&2; exit 2; }
      irrelevant+=("$pattern")
      ;;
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
      decide all "The push has no base commit."
    fi
    if ! git cat-file -e "$before^{commit}" 2>/dev/null; then
      decide all "The base commit $before of the push is not available."
    fi
    if ! git merge-base --is-ancestor "$before" "$head"; then
      decide all "The base commit $before is no ancestor of $head, for example after a force push."
    fi
    base=$before
    ;;
  *)
    decide all "Event $EVENT_NAME runs everything."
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
  decide none "No path changed between $base and $head."
fi

selected=""
reason=""
for path in "${paths[@]}"; do
  matched=false
  for i in "${!rule_patterns[@]}"; do
    # shellcheck disable=SC2053 # the pattern is meant to be a glob
    if [[ $path == ${rule_patterns[$i]} ]]; then
      matched=true
      if [ -z "${rule_groups[$i]}" ]; then
        decide all "Input of every group changed: \`$path\`."
      fi
      for group in ${rule_groups[$i]}; do
        [[ " $selected " == *" $group "* ]] || selected="${selected:+$selected }$group"
      done
      [ -z "$reason" ] && reason="Input changed: \`$path\`."
    fi
  done
  if [ "$matched" = false ] &&
     { [ ${#irrelevant[@]} -eq 0 ] || ! matches "$path" "${irrelevant[@]}"; }; then
    decide all "Path in no group, so everything runs: \`$path\`."
  fi
done

if [ -n "$selected" ]; then
  decide "$selected" "$reason"
fi
decide none "All ${#paths[@]} changed paths are on the list of irrelevant paths."
