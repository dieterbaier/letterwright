// Measures the frontend side of the resource gate and writes the result in the
// format of result.schema.json (ADR-027). The job `resources` of build.yml runs
// it after building the packages; it fails only on a technical error, never on
// a regression (ADR-029, "Measuring separated from judging").
//
// Usage: node src/measure.mjs <result.json>
// Environment: GITHUB_SHA, GITHUB_RUN_ID, ImageOS and ImageVersion when run in
// GitHub Actions; git and placeholders otherwise.
import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import { cpus } from 'node:os';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { measureBundle } from './bundle.mjs';
import { qualityDir, readJson, schemaErrors } from './files.mjs';

export const RESULT_SCHEMA = 1;

const packageDir = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const harness = readJson(resolve(packageDir, 'package.json'));

/** The key of the measuring context as it actually is, not as declared. */
export function actualKey(declared) {
  return {
    harness: `${harness.name}@${harness.version}`,
    resultSchema: RESULT_SCHEMA,
    node: process.versions.node,
    gzipLevel: declared.gzipLevel,
    referenceLoads: {},
  };
}

function commit() {
  return process.env.GITHUB_SHA ?? execFileSync('git', ['rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
}

function main(out) {
  const declared = readJson(resolve(qualityDir, 'comparability.json')).key;
  const bundle = measureBundle({
    id: 'qs-017.bundle.components.gzip-bytes',
    load: '@dieterbaier/letterwright',
    dist: resolve(packageDir, '../components/dist'),
    gzipLevel: declared.gzipLevel,
  });
  const result = {
    schemaVersion: RESULT_SCHEMA,
    context: {
      commit: commit(),
      runId: process.env.GITHUB_RUN_ID ?? 'local',
      date: new Date().toISOString(),
      runnerImage: process.env.ImageOS ? `${process.env.ImageOS} ${process.env.ImageVersion ?? ''}`.trim() : 'local',
      cpuModel: cpus()[0]?.model ?? 'unknown',
      key: actualKey(declared),
    },
    records: [bundle.record],
  };
  const errors = schemaErrors('result', result);
  if (errors.length > 0) {
    throw new Error(`the measurement produced an invalid result:\n${errors.join('\n')}`);
  }
  mkdirSync(dirname(out), { recursive: true });
  writeFileSync(out, `${JSON.stringify(result, null, 2)}\n`);
  console.log(`Bundle files: ${bundle.files.join(', ')}`);
  console.log(`Wrote ${out}`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const out = process.argv[2];
  if (!out) {
    console.error('usage: node src/measure.mjs <result.json>');
    process.exit(2);
  }
  main(resolve(out));
}
