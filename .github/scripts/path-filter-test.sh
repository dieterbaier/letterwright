#!/usr/bin/env bash
# Tests .github/scripts/path-filter.sh with the path lists of
# architekturdoku.yml and build.yml (ADR-029), and
# .github/scripts/pages-guard.sh (#138). Each case commits a change in a
# throwaway clone and checks the decision, for build.yml per group. Exits
# non-zero when a case fails.
#
# Usage: path-filter-test.sh

set -u

repo=$(git rev-parse --show-toplevel)
filter=$repo/.github/scripts/path-filter.sh
docs=$repo/.github/path-filter/architekturdoku.txt
build=$repo/.github/path-filter/build.txt
list=$docs
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

git clone -q --no-local "$repo" "$work/clone"
cd "$work/clone" || exit 2
git config user.email test@example.invalid
git config user.name test
start=$(git rev-parse HEAD)
failures=0

check() {
  local name=$1 expected=$2; shift 2
  local out rc got
  out=$(env "$@" GITHUB_OUTPUT=/dev/stdout GITHUB_STEP_SUMMARY=/dev/null bash "$filter" "$list" 2>&1)
  rc=$?
  got=$(printf '%s\n' "$out" | grep -o '^run[a-z_]*=[a-z]*' | LC_ALL=C sort | tr '\n' ' ' | sed 's/ $//')
  [ -n "$got" ] || got="exit=$rc"
  if [ "$got" = "$expected" ]; then
    printf 'ok    %s\n' "$name"
  else
    printf 'FAIL  %s: expected %s, got %s\n' "$name" "$expected" "$got"
    failures=$((failures + 1))
  fi
}

# Commits a change of the given paths on top of the start commit and prints
# the new commit. The fixtures are added with --force, so the ignore rules of
# the repository cannot change what a case tests. A failed preparation ends the
# whole test with exit 2 instead of turning into a wrong decision.
change() {
  {
    git checkout -q "$start" &&
    for path in "$@"; do
      mkdir -p "$(dirname "$path")" && echo change >> "$path" || return 1
    done &&
    git add --force -- "$@" &&
    git commit -q -m test &&
    git rev-parse HEAD
  } || { echo "could not prepare the fixture: $*" >&2; return 1; }
}

head=$(change README.md) || exit 2
check "README only, push" run=false EVENT_NAME=push BEFORE_SHA="$start" HEAD_SHA="$head"
head=$(change src/application/backend/Example.java) || exit 2
check "application code only, push" run=false EVENT_NAME=push BEFORE_SHA="$start" HEAD_SHA="$head"
head=$(change src/quality/resources/budgets.json) || exit 2
check "budgets of the resource gate only, push" run=false EVENT_NAME=push BEFORE_SHA="$start" HEAD_SHA="$head"
head=$(change diary/example.adoc progress/example.adoc) || exit 2
check "diary and progress, push" run=false EVENT_NAME=push BEFORE_SHA="$start" HEAD_SHA="$head"
head=$(change src/docs/arc42/example.adoc README.md) || exit 2
check "documentation and README, pull request" run=true EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change features/example.feature) || exit 2
check "feature file, pull request" run=true EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change skills/example/SKILL.md) || exit 2
check "skill, pull request" run=true EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change unknown/example.txt README.md) || exit 2
check "path in no group, pull request" run=true EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change .github/workflows/build.yml) || exit 2
check "application workflow only, pull request" run=false EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change build/example.adoc) || exit 2
check "path ignored by .gitignore, pull request" run=true EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"

{
  git checkout -q "$start" &&
  git mv README.md src/docs/moved-readme.md &&
  git commit -q -m test
} || { echo "could not prepare the rename" >&2; exit 2; }
head=$(git rev-parse HEAD)
check "rename into the documentation, pull request" run=true EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"

readme=$(change README.md) || exit 2
code=$(change src/application/Example.java) || exit 2
check "push without base commit" run=true EVENT_NAME=push BEFORE_SHA=0000000000000000000000000000000000000000 HEAD_SHA="$readme"
check "push with unknown base commit" run=true EVENT_NAME=push BEFORE_SHA=1234567890123456789012345678901234567890 HEAD_SHA="$readme"
check "push with non-ancestor base, force push" run=true EVENT_NAME=push BEFORE_SHA="$code" HEAD_SHA="$readme"
check "manual start" run=true EVENT_NAME=workflow_dispatch HEAD_SHA="$readme"
check "technical error of the comparison" exit=128 EVENT_NAME=pull_request BASE_SHA=deadbeef HEAD_SHA="$readme"
check "push without changes" run=false EVENT_NAME=push BEFORE_SHA="$start" HEAD_SHA="$start"

# build.yml: one decision per group
list=$build
all="run=true run_backend=true run_frontend=true run_resources=true"
none="run=false run_backend=false run_frontend=false run_resources=false"
head=$(change src/application/backend/Example.java) || exit 2
check "build: backend code, pull request" "run=true run_backend=true run_frontend=false run_resources=true" EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change src/application/frontend/packages/components/src/Example.ts) || exit 2
check "build: frontend code, push" "run=true run_backend=false run_frontend=true run_resources=true" EVENT_NAME=push BEFORE_SHA="$start" HEAD_SHA="$head"
head=$(change src/application/backend/Example.java src/application/frontend/packages/components/src/Example.ts) || exit 2
check "build: backend and frontend, pull request" "$all" EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change src/quality/resources/budgets.json) || exit 2
check "build: budgets, pull request" "$all" EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change src/application/frontend/packages/resource-measurement/src/verdict.mjs) || exit 2
check "build: measurement code, pull request" "$all" EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change gradle/libs.versions.toml) || exit 2
check "build: version catalog, pull request" "$all" EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change src/docs/arc42/example.adoc diary/example.adoc README.md) || exit 2
check "build: documentation, diary and README, push" "$none" EVENT_NAME=push BEFORE_SHA="$start" HEAD_SHA="$head"
head=$(change .github/scripts/pages-guard.sh) || exit 2
check "build: guard of the documentation pipeline, pull request" "$none" EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change .github/workflows/architekturdoku.yml) || exit 2
check "build: documentation workflow only, pull request" "$none" EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
head=$(change unknown/example.txt README.md) || exit 2
check "build: path in no group, pull request" "$all" EVENT_NAME=pull_request BASE_SHA="$start" HEAD_SHA="$head"
check "build: manual start" "$all" EVENT_NAME=workflow_dispatch HEAD_SHA="$readme"
check "build: push without base commit" "$all" EVENT_NAME=push BEFORE_SHA=0000000000000000000000000000000000000000 HEAD_SHA="$readme"
check "build: push with non-ancestor base, force push" "$all" EVENT_NAME=push BEFORE_SHA="$code" HEAD_SHA="$readme"
check "build: technical error of the comparison" exit=128 EVENT_NAME=pull_request BASE_SHA=deadbeef HEAD_SHA="$readme"

# pages-guard.sh: may an older run still publish? (#138)
guard=$repo/.github/scripts/pages-guard.sh
check_guard() {
  local name=$1 expected=$2 commit=$3 head=$4 got
  got=$(GITHUB_OUTPUT=/dev/stdout GITHUB_STEP_SUMMARY=/dev/null bash "$guard" "$commit" "$head" 2>&1 || echo "exit=$?")
  if [ "$got" = "$expected" ]; then
    printf 'ok    %s\n' "$name"
  else
    printf 'FAIL  %s: expected %s, got %s\n' "$name" "$expected" "$got"
    failures=$((failures + 1))
  fi
}

# Builds a line of commits on top of the start commit, one per argument; each
# argument names the path that commit changes. Prints the commits in order.
line() {
  git checkout -q "$start" || return 1
  for path in "$@"; do
    { mkdir -p "$(dirname "$path")" && echo change >> "$path" &&
      git add --force -- "$path" && git commit -q -m "test $path" &&
      git rev-parse HEAD; } || return 1
  done
}

out=$(line src/docs/a.adoc) || exit 2; read -r -d '' -a c <<< "$out" || true
check_guard "guard: own commit is the head" publish=true "${c[0]}" "${c[0]}"
out=$(line src/docs/a.adoc diary/day.adoc progress/topic.adoc) || exit 2; read -r -d '' -a c <<< "$out" || true
check_guard "guard: only diary and progress after the run" publish=true "${c[0]}" "${c[2]}"
out=$(line src/docs/a.adoc src/docs/b.adoc) || exit 2; read -r -d '' -a c <<< "$out" || true
check_guard "guard: newer documentation change" publish=false "${c[0]}" "${c[1]}"
out=$(line src/docs/a.adoc src/docs/b.adoc diary/day.adoc) || exit 2; read -r -d '' -a c <<< "$out" || true
check_guard "guard: newer documentation change, then a diary push" publish=false "${c[0]}" "${c[2]}"
out=$(line src/docs/a.adoc unknown/file.txt) || exit 2; read -r -d '' -a c <<< "$out" || true
check_guard "guard: newer path in no group" publish=false "${c[0]}" "${c[1]}"
out=$(line src/docs/a.adoc) || exit 2; read -r -d '' -a a <<< "$out" || true
out=$(line README.md) || exit 2; read -r -d '' -a b <<< "$out" || true
check_guard "guard: run commit no ancestor of main, force push" publish=false "${a[0]}" "${b[0]}"

if [ "$failures" -gt 0 ]; then
  echo "$failures case(s) failed" >&2
  exit 1
fi
echo "all cases passed"
