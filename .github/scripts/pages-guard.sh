#!/usr/bin/env bash
# Decides whether a run of architekturdoku.yml on main may publish its build
# on GitHub Pages (#138, ADR-029).
#
# GitHub starts queued runs in the order they entered the queue, not in the
# order of the pushes, so an older run can come last. This guard asks the path
# filter whether an input of the documentation changed between the commit of
# the run and the current head of main:
#   * yes: the run of that newer change builds and publishes, or already has;
#     this run does not publish, so it never overwrites a newer state;
#   * no: everything after this commit is irrelevant for the documentation,
#     for example a diary push; this run publishes the latest state.
# Every case in which the filter runs everything (no usable comparison, for
# example after a force push) counts as "yes": a newer run publishes.
#
# Usage: pages-guard.sh <commit of the run> <head of main>
# Output: publish=true or publish=false.

set -euo pipefail

commit=${1:?commit of the run missing}
head=${2:?head of main missing}
here=$(cd "$(dirname "$0")" && pwd)
output=${GITHUB_OUTPUT:-/dev/stdout}
summary=${GITHUB_STEP_SUMMARY:-/dev/stderr}

decision=$(EVENT_NAME=push BEFORE_SHA="$commit" HEAD_SHA="$head" \
  GITHUB_OUTPUT=/dev/stdout GITHUB_STEP_SUMMARY=/dev/null \
  bash "$here/path-filter.sh" "$here/../path-filter/architekturdoku.txt")

case "$decision" in
  run=false)
    echo "publish=true" >> "$output"
    echo "Publish: nothing after $commit up to $head changes the documentation." >> "$summary"
    ;;
  run=true)
    echo "publish=false" >> "$output"
    echo "Do not publish: the documentation changed after $commit up to $head; the newer run publishes." >> "$summary"
    ;;
  *)
    echo "unexpected decision of the path filter: $decision" >&2
    exit 1
    ;;
esac
