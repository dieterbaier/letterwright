// Command line of the verdict for the job `resource-verdict` of build.yml
// (ADR-029). Reads the files, decides, writes the job summary and exits 1 when
// the gate fails.
//
// Usage: node src/verdict-cli.mjs --event <event> --result <file>
//          [--baseline <file> --baseline-budgets <file>]
//          [--base-budgets <file> --base-comparability <file>]
//          [--approvals <file>] [--out <verdict.json>]
// A file passed but absent counts as missing: an absent result fails, an
// absent baseline means bootstrap, absent merge-base files mean that the
// pull request introduces them.
import { existsSync, appendFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { parseArgs } from 'node:util';
import { collectApprovals } from './approval.mjs';
import { qualityDir, readJson } from './files.mjs';
import { judge, summary } from './verdict.mjs';

const { values: args } = parseArgs({
  options: {
    event: { type: 'string' },
    result: { type: 'string' },
    baseline: { type: 'string' },
    'baseline-budgets': { type: 'string' },
    'base-budgets': { type: 'string' },
    'base-comparability': { type: 'string' },
    approvals: { type: 'string' },
    out: { type: 'string' },
  },
});

const optional = (path) => (path && existsSync(path) ? readJson(path) : null);

if (!['pull_request', 'push', 'workflow_dispatch'].includes(args.event)) {
  console.error(`unknown or missing --event: ${args.event}`);
  process.exit(2);
}
const pullRequest = args.event === 'pull_request';

let approvals = { regression: null, rebaselining: null, notes: [] };
if (pullRequest) {
  if (!args.approvals || !existsSync(args.approvals)) {
    console.error('a pull request needs --approvals with the comments and labels read at run time');
    process.exit(2);
  }
  approvals = collectApprovals(readJson(args.approvals));
}

const baseBudgets = optional(args['base-budgets']);
const baseComparability = optional(args['base-comparability']);
const verdict = judge({
  event: args.event,
  budgets: readJson(resolve(qualityDir, 'budgets.json')),
  comparability: readJson(resolve(qualityDir, 'comparability.json')),
  base: baseBudgets && baseComparability ? { budgets: baseBudgets, comparability: baseComparability } : null,
  result: optional(args.result),
  baseline: optional(args.baseline),
  baselineBudgets: optional(args['baseline-budgets']),
  approvals,
});
verdict.notes.push(...approvals.notes);

const text = summary(verdict);
console.log(text);
if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${text}\n`);
if (args.out) writeFileSync(args.out, `${JSON.stringify(verdict, null, 2)}\n`);
process.exit(verdict.passed ? 0 : 1);
