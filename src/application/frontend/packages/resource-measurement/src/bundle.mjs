// Bundle size of QS-017: the JavaScript and CSS files of a built package,
// each compressed with gzip, summed up (ADR-027, "Bundle size").
import { readdirSync, readFileSync } from 'node:fs';
import { join, relative } from 'node:path';
import { gzipSync } from 'node:zlib';
import { REPETITIONS, median } from './stats.mjs';

const SHIPPED = /\.(m?js|css)$/;

/** Lists the files of a build output that a browser loads, sorted. */
export function shippedFiles(dist) {
  return readdirSync(dist, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile() && SHIPPED.test(entry.name))
    .map((entry) => join(entry.parentPath, entry.name))
    .sort();
}

/**
 * Measures the compressed size of a built package. Fails when the build output
 * holds no shipped file, because a size of 0 would pass every comparison.
 */
export function measureBundle({ id, load, dist, gzipLevel }) {
  const files = shippedFiles(dist);
  if (files.length === 0) {
    throw new Error(`no JavaScript or CSS file in ${dist}; was the package built?`);
  }
  const values = [];
  for (let i = 0; i < REPETITIONS; i++) {
    values.push(
      files.reduce((sum, file) => sum + gzipSync(readFileSync(file), { level: gzipLevel }).length, 0),
    );
  }
  return {
    record: {
      id,
      scenario: 'QS-017',
      operation: 'bundle',
      load,
      parallelism: 1,
      metric: 'bundleSizeGzip',
      unit: 'bytes',
      values,
      median: median(values),
    },
    files: files.map((file) => relative(dist, file)),
  };
}
