// Builders for budgets, keys, results and baselines in the tests.
import { median } from '../src/stats.mjs';

export const HEAD = 'a'.repeat(40);
export const BASE_COMMIT = 'b'.repeat(40);
export const BUNDLE = 'qs-017.bundle.components.gzip-bytes';

export function key(overrides = {}) {
  return {
    harness: '@letterwright/resource-measurement@0.1.0',
    resultSchema: 1,
    node: '24.15.0',
    gzipLevel: 9,
    referenceLoads: {},
    ...overrides,
  };
}

export function metric(overrides = {}) {
  return {
    id: BUNDLE,
    scenario: 'QS-017',
    operation: 'bundle',
    load: '@dieterbaier/letterwright',
    parallelism: 1,
    metric: 'bundleSizeGzip',
    unit: 'bytes',
    kind: 'gate',
    tolerance: 0.05,
    budget: null,
    events: ['pull_request', 'push', 'workflow_dispatch'],
    source: 'test',
    ...overrides,
  };
}

export function budgets(...metrics) {
  return { schemaVersion: 1, metrics: metrics.length > 0 ? metrics : [metric()] };
}

export function comparability(overrides = {}) {
  return { schemaVersion: 1, key: key(overrides) };
}

export function record(id, value, overrides = {}) {
  const values = Array.isArray(value) ? value : [value, value, value, value, value];
  const base = metric({ id, ...overrides });
  return {
    id,
    scenario: base.scenario,
    operation: base.operation,
    load: base.load,
    parallelism: base.parallelism,
    metric: base.metric,
    unit: base.unit,
    values,
    median: median(values),
  };
}

export function result(records, { commit = HEAD, keyOverrides = {} } = {}) {
  return {
    schemaVersion: 1,
    context: {
      commit,
      runId: '1',
      date: '2026-12-04T12:00:00.000Z',
      runnerImage: 'ubuntu24 20261201',
      cpuModel: 'test',
      key: key(keyOverrides),
    },
    records,
  };
}

export const noApprovals = { regression: null, rebaselining: null };

export function approval(metrics, kind = 'accepted-regression') {
  return { kind, head: HEAD, metrics, reason: 'QG-002: fidelity of the preview needs the larger font subset' };
}
