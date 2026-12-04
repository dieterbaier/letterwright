// Runs scripts/publish-baseline.sh against a throwaway bare repository.
import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { beforeEach, describe, it } from 'node:test';
import { fileURLToPath } from 'node:url';
import { BUNDLE, record, result } from './fixtures.mjs';

const script = resolve(dirname(fileURLToPath(import.meta.url)), '../scripts/publish-baseline.sh');
let work;
let clone;
let commits;

// Hooks of the developer's machine stay out of the throwaway repositories; a
// local pre-push hook may refuse pushes from temporary directories.
const env = { ...process.env, GIT_CONFIG_COUNT: '1', GIT_CONFIG_KEY_0: 'core.hooksPath', GIT_CONFIG_VALUE_0: '/dev/null' };
const git = (cwd, ...args) => execFileSync('git', args, { cwd, env, encoding: 'utf8' }).trim();

function publish(commit, keyOverrides = {}) {
  const file = join(work, `result-${commit}.json`);
  writeFileSync(file, JSON.stringify(result([record(BUNDLE, 1000)], { commit, keyOverrides })));
  return spawnSync('bash', [script, file], { cwd: clone, env, encoding: 'utf8' });
}

const baseline = () => JSON.parse(git(clone, 'show', 'origin/resource-baseline:baseline.json'));

beforeEach(() => {
  work = mkdtempSync(join(tmpdir(), 'publish-'));
  const remote = join(work, 'remote.git');
  clone = join(work, 'clone');
  git(work, 'init', '--quiet', '--bare', '--initial-branch=main', remote);
  git(work, 'clone', '--quiet', remote, clone);
  git(clone, 'config', 'user.email', 'test@example.invalid');
  git(clone, 'config', 'user.name', 'test');
  commits = [];
  for (const n of [1, 2, 3]) {
    writeFileSync(join(clone, 'file.txt'), `${n}\n`);
    git(clone, 'add', 'file.txt');
    git(clone, 'commit', '--quiet', '-m', `commit ${n}`);
    commits.push(git(clone, 'rev-parse', 'HEAD'));
  }
  git(clone, 'push', '--quiet', 'origin', 'main');
});

describe('publish-baseline.sh', () => {
  it('creates the branch with the first baseline, holding only baseline.json', () => {
    const run = publish(commits[0]);
    assert.equal(run.status, 0, run.stderr);
    git(clone, 'fetch', '--quiet', 'origin');
    assert.equal(baseline().context.commit, commits[0]);
    assert.equal(git(clone, 'ls-tree', '--name-only', 'origin/resource-baseline'), 'baseline.json');
  });

  it('publishes a newer commit as a fast-forward', () => {
    publish(commits[0]);
    const run = publish(commits[2]);
    assert.equal(run.status, 0, run.stderr);
    git(clone, 'fetch', '--quiet', 'origin');
    assert.equal(baseline().context.commit, commits[2]);
    assert.equal(git(clone, 'rev-list', '--count', 'origin/resource-baseline'), '2');
  });

  it('never overwrites a newer baseline with an older or the same commit', () => {
    publish(commits[2]);
    for (const commit of [commits[1], commits[2]]) {
      const run = publish(commit);
      assert.equal(run.status, 0, run.stderr);
    }
    git(clone, 'fetch', '--quiet', 'origin');
    assert.equal(baseline().context.commit, commits[2]);
    assert.equal(git(clone, 'rev-list', '--count', 'origin/resource-baseline'), '1');
  });

  it('marks a baseline published under a new key as rebaselined', () => {
    publish(commits[0]);
    const run = publish(commits[1], { node: '24.16.0' });
    assert.equal(run.status, 0, run.stderr);
    git(clone, 'fetch', '--quiet', 'origin');
    assert.equal(baseline().rebaselined.previousKey.node, '24.15.0');
    assert.equal(baseline().context.key.node, '24.16.0');
  });

  it('fails when the commit of the result is not in the clone', () => {
    const run = publish('f'.repeat(40));
    assert.notEqual(run.status, 0);
  });
});
