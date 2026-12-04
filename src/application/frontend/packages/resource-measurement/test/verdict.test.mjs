import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { judge, summary } from '../src/verdict.mjs';
import {
  BASE_COMMIT,
  BUNDLE,
  approval,
  budgets,
  comparability,
  metric,
  noApprovals,
  record,
  result,
} from './fixtures.mjs';

const baseline = (value, options = {}) => result([record(BUNDLE, value)], { commit: BASE_COMMIT, ...options });

function pullRequest(overrides = {}) {
  return judge({
    event: 'pull_request',
    budgets: budgets(),
    comparability: comparability(),
    base: { budgets: budgets(), comparability: comparability() },
    result: result([record(BUNDLE, 1000)]),
    baseline: baseline(1000),
    baselineBudgets: budgets(),
    approvals: noApprovals,
    ...overrides,
  });
}

function onMain(overrides = {}) {
  return judge({
    event: 'push',
    budgets: budgets(),
    comparability: comparability(),
    base: null,
    result: result([record(BUNDLE, 1000)]),
    baseline: baseline(1000),
    baselineBudgets: budgets(),
    approvals: noApprovals,
    ...overrides,
  });
}

const rebaselining = (metrics) => ({ regression: null, rebaselining: approval(metrics, 'rebaselining') });

describe('verdict in a pull request', () => {
  it('passes within the tolerance', () => {
    const verdict = pullRequest({ result: result([record(BUNDLE, 1050)]) });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.equal(verdict.rows[0].status, 'ok');
  });

  it('fails when the bundle size grows by more than 5 %', () => {
    const verdict = pullRequest({ result: result([record(BUNDLE, 1051)]) });
    assert.equal(verdict.passed, false);
    assert.match(verdict.failures[0], /without an approval: qs-017/);
    assert.equal(verdict.rows[0].status, 'regression');
  });

  it('lifts a regression with the approval of the owner for this metric', () => {
    const verdict = pullRequest({
      result: result([record(BUNDLE, 1200)]),
      approvals: { regression: approval([BUNDLE]), rebaselining: null },
    });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.match(verdict.notes.join('\n'), /Accepted regression approved/);
  });

  it('does not lift a regression with an approval for another metric', () => {
    const verdict = pullRequest({
      result: result([record(BUNDLE, 1200)]),
      approvals: { regression: approval(['another.metric']), rebaselining: null },
    });
    assert.equal(verdict.passed, false);
  });

  it('passes without a baseline and says that nothing was compared (bootstrap)', () => {
    const verdict = pullRequest({ baseline: null });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.match(verdict.notes[0], /no regression comparison \(bootstrap\)/);
    assert.match(summary(verdict), /no comparison \(bootstrap\)/);
  });

  it('checks budgets also without a baseline', () => {
    const limited = budgets(metric({ budget: 900 }));
    const verdict = pullRequest({ baseline: null, budgets: limited, base: { budgets: limited, comparability: comparability() } });
    assert.equal(verdict.passed, false);
    assert.match(verdict.failures[0], /qs-017/);
  });

  it('lifts a budget violation only together with a change of the budget', () => {
    const before = budgets(metric({ budget: 900 }));
    const unchanged = pullRequest({
      budgets: before,
      base: { budgets: before, comparability: comparability() },
      approvals: { regression: approval([BUNDLE]), rebaselining: null },
    });
    assert.equal(unchanged.passed, false);
    assert.match(unchanged.failures[0], /only together with a change of the budget/);

    const raised = pullRequest({
      budgets: budgets(metric({ budget: 950 })),
      base: { budgets: before, comparability: comparability() },
      approvals: { regression: approval([BUNDLE]), rebaselining: null },
    });
    assert.equal(raised.passed, true, summary(raised));
  });

  it('fails when an expected value is missing, even with an approval', () => {
    const verdict = pullRequest({ result: result([]), approvals: { regression: approval([BUNDLE]), rebaselining: null } });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /expected value of qs-017.* is missing/);
  });

  it('fails when the result is missing', () => {
    const verdict = pullRequest({ result: null });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /result of the measurement is missing/);
  });

  it('fails on a metric that budgets.json does not expect', () => {
    const verdict = pullRequest({ result: result([record(BUNDLE, 1000), record('unknown.metric', 1)]) });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors.join('\n'), /unknown.metric is not an expected metric/);
  });

  it('fails when the median does not match the values', () => {
    const tampered = record(BUNDLE, [1, 2, 3, 4, 5]);
    tampered.median = 1;
    const verdict = pullRequest({ result: result([tampered]) });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /median 1 does not match/);
  });

  it('fails when the measuring context differs from the reviewed key', () => {
    const verdict = pullRequest({ result: result([record(BUNDLE, 1000)], { keyOverrides: { node: '24.16.0' } }) });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /differs from the reviewed key/);
  });

  it('fails closed when the baseline has another key and the pull request declares no change', () => {
    const verdict = pullRequest({ baseline: baseline(1000, { keyOverrides: { node: '24.14.0' } }) });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /unexpected mismatch/);
  });

  it('needs the approval of the owner when the pull request changes the key', () => {
    const base = { budgets: budgets(), comparability: comparability({ node: '24.14.0' }) };
    const old = baseline(1000, { keyOverrides: { node: '24.14.0' } });
    const without = pullRequest({ base, baseline: old, result: result([record(BUNDLE, 2000)]) });
    assert.equal(without.passed, false);
    assert.match(without.failures[0], /rebaselining without the owner's approval/);
    assert.equal(without.rows[0].status, 'no comparison (rebaselining)');

    const approved = pullRequest({
      base,
      baseline: old,
      result: result([record(BUNDLE, 2000)]),
      approvals: { regression: null, rebaselining: approval([BUNDLE], 'rebaselining') },
    });
    assert.equal(approved.passed, true, summary(approved));
  });

  it('needs the approval of the owner when the pull request redefines a metric', () => {
    const verdict = pullRequest({ budgets: budgets(metric({ tolerance: 0.1 })) });
    assert.equal(verdict.passed, false);
    assert.match(verdict.failures[0], /rebaselining/);
  });

  it('needs the approval of the owner when the pull request downgrades a gate metric to a report metric', () => {
    const downgraded = budgets(metric({ kind: 'report', tolerance: null }));
    const without = pullRequest({ budgets: downgraded, result: result([record(BUNDLE, 5000)]) });
    assert.equal(without.passed, false);
    assert.match(without.failures[0], /rebaselining without the owner's approval for: qs-017/);
    assert.equal(without.rows[0].status, 'reported (rebaselining)');

    const approved = pullRequest({ budgets: downgraded, approvals: rebaselining([BUNDLE]) });
    assert.equal(approved.passed, true, summary(approved));
  });

  it('needs the approval of the owner when the pull request drops a metric', () => {
    const other = metric({ id: 'qs-017.bundle.other.gzip-bytes' });
    const before = budgets(metric(), other);
    const without = pullRequest({ base: { budgets: before, comparability: comparability() } });
    assert.equal(without.passed, false);
    assert.match(without.failures[0], /qs-017.bundle.other.gzip-bytes/);
    assert.match(without.notes.join('\n'), /dropped from budgets.json/);

    const approved = pullRequest({
      base: { budgets: before, comparability: comparability() },
      approvals: rebaselining([other.id]),
    });
    assert.equal(approved.passed, true, summary(approved));
  });

  it('needs the approval of the owner when the pull request removes a metric from an event', () => {
    const verdict = pullRequest({
      budgets: budgets(metric({ events: ['push', 'workflow_dispatch'] })),
      result: result([]),
    });
    assert.equal(verdict.passed, false);
    assert.match(verdict.failures[0], /rebaselining without the owner's approval for: qs-017/);
  });

  it('fails when an unchanged metric is missing from the baseline', () => {
    const empty = result([], { commit: BASE_COMMIT });
    const verdict = pullRequest({ baseline: empty });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /missing from the baseline, although its definition is unchanged/);
    assert.equal(verdict.rows[0].status, 'missing from the baseline');
    assert.equal(onMain({ baseline: empty }).passed, false);
  });

  it('tolerates a metric missing from the baseline that was introduced after it', () => {
    const empty = result([], { commit: BASE_COMMIT });
    const verdict = pullRequest({ baseline: empty, baselineBudgets: { schemaVersion: 1, metrics: [] } });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.equal(verdict.rows[0].status, 'no comparison (introduced or redefined after the baseline)');
  });

  it('fails without the definitions at the commit of the baseline', () => {
    const verdict = pullRequest({ baselineBudgets: null });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /budgets.json at the commit of the baseline is missing/);
  });

  it('compares no new metric and needs no approval for it', () => {
    const added = metric({ id: 'qs-017.bundle.other.gzip-bytes' });
    const verdict = pullRequest({
      budgets: budgets(metric(), added),
      result: result([record(BUNDLE, 1000), record(added.id, 5000)]),
    });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.equal(verdict.rows[1].status, 'no comparison (new metric)');
  });

  it('changes nothing when only the budget or the source of a metric changes', () => {
    const verdict = pullRequest({ budgets: budgets(metric({ budget: 2000, source: 'changed' })) });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.equal(verdict.rows[0].status, 'ok');
  });

  it('lists report metrics without judging them', () => {
    const report = metric({ id: 'qs-018.db.size', kind: 'report', tolerance: null });
    const definitions = budgets(metric(), report);
    const verdict = pullRequest({
      budgets: definitions,
      base: { budgets: definitions, comparability: comparability() },
      result: result([record(BUNDLE, 1000), record(report.id, 99999)]),
    });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.equal(verdict.rows[1].status, 'reported');
  });

  it('expects a metric only in the events it names', () => {
    const mainOnly = metric({ id: 'qs-019.sci', kind: 'report', tolerance: null, events: ['push'] });
    const definitions = budgets(metric(), mainOnly);
    const verdict = pullRequest({ budgets: definitions, base: { budgets: definitions, comparability: comparability() } });
    assert.equal(verdict.passed, true, summary(verdict));
    const missingOnMain = onMain({ budgets: definitions });
    assert.equal(missingOnMain.passed, false);
  });
});

describe('verdict on main', () => {
  it('reports a regression without failing, so the baseline follows an accepted regression', () => {
    const verdict = onMain({ result: result([record(BUNDLE, 1500)]) });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.equal(verdict.rows[0].status, 'regression (reported on main)');
  });

  it('fails over budget', () => {
    const verdict = onMain({ budgets: budgets(metric({ budget: 999 })) });
    assert.equal(verdict.passed, false);
    assert.match(verdict.failures[0], /Budget exceeded on push/);
  });

  it('publishes under a new key without comparing', () => {
    const verdict = onMain({ baseline: baseline(1000, { keyOverrides: { node: '24.14.0' } }) });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.equal(verdict.rows[0].status, 'no comparison (rebaselined)');
  });

  it('does not compare a metric redefined after the baseline was published', () => {
    const verdict = onMain({
      budgets: budgets(metric({ tolerance: 0.1 })),
      result: result([record(BUNDLE, 3000)]),
    });
    assert.equal(verdict.passed, true, summary(verdict));
    assert.equal(verdict.rows[0].status, 'no comparison (introduced or redefined after the baseline)');
  });

  it('fails a manual run whose measuring context differs from the reviewed key', () => {
    const verdict = onMain({
      event: 'workflow_dispatch',
      result: result([record(BUNDLE, 1000)], { keyOverrides: { gzipLevel: 6 } }),
    });
    assert.equal(verdict.passed, false);
  });
});

describe('schemas', () => {
  it('rejects an invalid budgets.json', () => {
    const verdict = pullRequest({ budgets: { schemaVersion: 1, metrics: [{ id: BUNDLE }] } });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /^budgets\/metrics\/0 must have required property/);
  });

  it('rejects a gate metric without tolerance and a report metric with a budget', () => {
    const verdict = pullRequest({
      budgets: budgets(metric({ tolerance: null }), metric({ id: 'r', kind: 'report', tolerance: null, budget: 5 })),
    });
    assert.equal(verdict.passed, false);
    assert.ok(verdict.errors.length >= 2, verdict.errors.join('\n'));
  });

  it('rejects a result with fewer than 5 values', () => {
    const short = record(BUNDLE, [1, 2, 3]);
    const verdict = pullRequest({ result: result([short]) });
    assert.equal(verdict.passed, false);
    assert.match(verdict.errors[0], /values must NOT have fewer than 5 items/);
  });
});
