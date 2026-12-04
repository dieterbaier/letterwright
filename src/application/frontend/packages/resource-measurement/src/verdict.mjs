// The verdict of the resource gate (ADR-027, ADR-029): compares a measured
// result with the baseline of main and the budgets, and decides. Pure
// function; verdict-cli.mjs reads the files and the approvals.
import { isDeepStrictEqual } from 'node:util';
import { schemaErrors } from './files.mjs';
import { median } from './stats.mjs';

const EPSILON = 1e-9;

// Budget and source may change without redefining a metric; any other field
// is part of its definition.
function definitionOf(metric) {
  return Object.fromEntries(Object.entries(metric).filter(([field]) => field !== 'budget' && field !== 'source'));
}

function sameDefinition(a, b) {
  return isDeepStrictEqual(definitionOf(a), definitionOf(b));
}

function relativeChange(current, base) {
  if (base === 0) return current === 0 ? 0 : Infinity;
  return (current - base) / base;
}

function percent(ratio) {
  if (ratio === null) return '–';
  if (!Number.isFinite(ratio)) return '+∞ %';
  const value = (ratio * 100).toFixed(1);
  return `${ratio >= 0 ? '+' : ''}${value} %`;
}

/**
 * @param {object} input
 * @param {'pull_request' | 'push' | 'workflow_dispatch'} input.event
 * @param {object} input.budgets     budgets.json of the commit under test
 * @param {object} input.comparability  comparability.json of the commit under test
 * @param {object | null} input.base  pull request only: {budgets, comparability} at the
 *        merge base, null when they did not exist there; ignored for other events
 * @param {object | null} input.result  the measured result, null when it is missing
 * @param {object | null} input.baseline  baseline.json of resource-baseline, null without one
 * @param {{regression: object | null, rebaselining: object | null}} input.approvals
 * @returns {{passed: boolean, errors: string[], failures: string[], notes: string[], rows: object[]}}
 */
export function judge({ event, budgets, comparability, base, result, baseline, approvals }) {
  const errors = [];
  const failures = [];
  const notes = [];
  const rows = [];
  const pullRequest = event === 'pull_request';
  const done = () => ({ passed: errors.length === 0 && failures.length === 0, errors, failures, notes, rows });

  errors.push(...schemaErrors('budgets', budgets), ...schemaErrors('comparability', comparability));
  if (result === null) errors.push('The result of the measurement is missing.');
  else errors.push(...schemaErrors('result', result));
  if (baseline !== null) errors.push(...schemaErrors('result', baseline).map((e) => `baseline: ${e}`));
  if (pullRequest && base !== null) {
    errors.push(...schemaErrors('budgets', base.budgets).map((e) => `merge base: ${e}`));
    errors.push(...schemaErrors('comparability', base.comparability).map((e) => `merge base: ${e}`));
  }
  if (errors.length > 0) return done();

  const declared = comparability.key;
  if (!isDeepStrictEqual(result.context.key, declared)) {
    errors.push(
      `The measuring context ${JSON.stringify(result.context.key)} differs from the reviewed key ` +
        `${JSON.stringify(declared)} in comparability.json.`,
    );
  }

  const definitions = new Map(budgets.metrics.map((m) => [m.id, m]));
  const expected = budgets.metrics.filter((m) => m.events.includes(event));
  const measured = new Map();
  for (const record of result.records) {
    if (measured.has(record.id)) errors.push(`Metric ${record.id} was measured twice.`);
    measured.set(record.id, record);
    const definition = definitions.get(record.id);
    if (!definition) {
      errors.push(`Metric ${record.id} is not an expected metric in budgets.json.`);
      continue;
    }
    for (const field of ['scenario', 'operation', 'load', 'parallelism', 'metric', 'unit']) {
      if (record[field] !== definition[field]) {
        errors.push(`Metric ${record.id}: ${field} is ${record[field]}, budgets.json says ${definition[field]}.`);
      }
    }
    if (Math.abs(record.median - median(record.values)) > EPSILON) {
      errors.push(`Metric ${record.id}: the median ${record.median} does not match its values.`);
    }
  }
  for (const metric of expected) {
    if (!measured.has(metric.id)) errors.push(`The expected value of ${metric.id} is missing.`);
  }
  if (errors.length > 0) return done();

  // Which metrics get no regression comparison, and why.
  const baseDefinitions = pullRequest && base !== null ? new Map(base.budgets.metrics.map((m) => [m.id, m])) : null;
  const keyChangedInPullRequest = pullRequest && base !== null && !isDeepStrictEqual(base.comparability.key, declared);
  const baselineKeyDiffers = baseline !== null && !isDeepStrictEqual(baseline.context.key, declared);

  if (baseline === null) {
    notes.push('No baseline on resource-baseline yet: no regression comparison (bootstrap).');
  } else if (baselineKeyDiffers && pullRequest && !keyChangedInPullRequest) {
    errors.push(
      'The baseline was measured under another comparability key, and this pull request declares no change ' +
        'of the key: unexpected mismatch.',
    );
    return done();
  } else if (baselineKeyDiffers) {
    notes.push(
      pullRequest
        ? 'This pull request changes the comparability key: deliberate rebaselining, no regression comparison.'
        : 'The comparability key differs from the baseline: rebaselining on main, no regression comparison.',
    );
  }

  const regressions = [];
  const overBudget = [];
  const rebaselined = [];
  const baselineRecords = new Map((baseline?.records ?? []).map((r) => [r.id, r]));

  for (const metric of expected) {
    const record = measured.get(metric.id);
    const row = {
      id: metric.id,
      kind: metric.kind,
      unit: metric.unit,
      median: record.median,
      baseline: null,
      change: null,
      tolerance: metric.tolerance,
      budget: metric.budget,
      status: 'ok',
    };
    rows.push(row);
    if (metric.kind === 'report') {
      row.status = 'reported';
      continue;
    }

    const baseDefinition = baseDefinitions?.get(metric.id);
    const isNew = pullRequest && (base === null || baseDefinition === undefined);
    const redefined = baseDefinition !== undefined && !sameDefinition(baseDefinition, metric);
    const baselineRecord = baselineRecords.get(metric.id);

    if (baseline === null) {
      row.status = 'no comparison (bootstrap)';
    } else if (isNew) {
      row.status = 'no comparison (new metric)';
    } else if (keyChangedInPullRequest || redefined) {
      row.status = 'no comparison (rebaselining)';
      rebaselined.push(metric.id);
    } else if (baselineKeyDiffers) {
      row.status = 'no comparison (rebaselined)';
    } else if (baselineRecord === undefined) {
      row.status = 'no comparison (not yet in the baseline)';
    } else {
      row.baseline = baselineRecord.median;
      row.change = relativeChange(record.median, baselineRecord.median);
      if (row.change > metric.tolerance + EPSILON) {
        regressions.push(metric.id);
        row.status = pullRequest ? 'regression' : 'regression (reported on main)';
      }
    }

    if (metric.budget !== null && record.median > metric.budget) {
      overBudget.push(metric.id);
      row.status = row.status === 'ok' ? 'over budget' : `${row.status}, over budget`;
    }
  }

  if (pullRequest) {
    const violating = [...new Set([...regressions, ...overBudget])];
    if (violating.length > 0) {
      const approval = approvals.regression;
      const uncovered = violating.filter((id) => !approval?.metrics.includes(id));
      const budgetUnchanged = overBudget.filter((id) => {
        const before = baseDefinitions?.get(id);
        return before === undefined || before.budget === definitions.get(id).budget;
      });
      if (uncovered.length > 0) {
        failures.push(`Tolerance or budget exceeded without an approval: ${uncovered.join(', ')}.`);
      } else if (budgetUnchanged.length > 0) {
        failures.push(
          `Budget exceeded: ${budgetUnchanged.join(', ')}. An approval lifts a budget violation only together ` +
            'with a change of the budget in the same pull request.',
        );
      } else {
        notes.push(`Accepted regression approved by the owner: ${violating.join(', ')}. Reason: ${approval.reason}`);
      }
    }
    if (rebaselined.length > 0) {
      const approval = approvals.rebaselining;
      const uncovered = rebaselined.filter((id) => !approval?.metrics.includes(id));
      if (uncovered.length > 0) {
        failures.push(`Deliberate rebaselining without the owner's approval for: ${uncovered.join(', ')}.`);
      } else {
        notes.push(`Rebaselining approved by the owner: ${rebaselined.join(', ')}. Reason: ${approval.reason}`);
      }
    }
  } else {
    if (overBudget.length > 0) {
      failures.push(`Budget exceeded on ${event}: ${overBudget.join(', ')}. The baseline stays unchanged.`);
    }
    if (regressions.length > 0) {
      notes.push(`Regression against the baseline, reported only on main: ${regressions.join(', ')}.`);
    }
  }
  return done();
}

/** Renders a verdict as Markdown for the job summary. */
export function summary(verdict) {
  const lines = ['### Resource gate', ''];
  lines.push(verdict.passed ? 'Verdict: **passed**.' : 'Verdict: **failed**.', '');
  if (verdict.rows.length > 0) {
    lines.push('| Metric | Kind | Median | Baseline | Change | Tolerance | Budget | Status |');
    lines.push('|---|---|---:|---:|---:|---:|---:|---|');
    for (const r of verdict.rows) {
      lines.push(
        `| ${r.id} | ${r.kind} | ${r.median} ${r.unit} | ${r.baseline ?? '–'} | ${percent(r.change)} | ` +
          `${r.tolerance === null ? '–' : percent(r.tolerance)} | ${r.budget ?? 'not set'} | ${r.status} |`,
      );
    }
    lines.push('');
  }
  for (const [title, items] of [
    ['Errors (never lifted)', verdict.errors],
    ['Failures', verdict.failures],
    ['Notes', verdict.notes],
  ]) {
    if (items.length === 0) continue;
    lines.push(`**${title}**`, '', ...items.map((item) => `* ${item}`), '');
  }
  return lines.join('\n');
}
