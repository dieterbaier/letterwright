import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, it } from 'node:test';
import { gzipSync } from 'node:zlib';
import { measureBundle } from '../src/bundle.mjs';
import { median } from '../src/stats.mjs';

describe('measureBundle', () => {
  it('sums the compressed JavaScript and CSS files and ignores type declarations and maps', () => {
    const dist = mkdtempSync(join(tmpdir(), 'bundle-'));
    mkdirSync(join(dist, 'chunks'));
    const js = 'export const a = 1;\n'.repeat(50);
    const css = '.lw-a { color: red }\n'.repeat(50);
    writeFileSync(join(dist, 'letterwright.js'), js);
    writeFileSync(join(dist, 'chunks', 'part.mjs'), js);
    writeFileSync(join(dist, 'letterwright.css'), css);
    writeFileSync(join(dist, 'index.d.ts'), 'export {};\n'.repeat(500));
    writeFileSync(join(dist, 'letterwright.js.map'), '{}'.repeat(500));

    const { record, files } = measureBundle({ id: 'b', load: 'pkg', dist, gzipLevel: 9 });

    const expected = 2 * gzipSync(js, { level: 9 }).length + gzipSync(css, { level: 9 }).length;
    assert.deepEqual(files, ['chunks/part.mjs', 'letterwright.css', 'letterwright.js']);
    assert.deepEqual(record.values, [expected, expected, expected, expected, expected]);
    assert.equal(record.median, expected);
    assert.equal(record.metric, 'bundleSizeGzip');
  });

  it('fails when the package was not built, instead of measuring 0 bytes', () => {
    const dist = mkdtempSync(join(tmpdir(), 'bundle-'));
    writeFileSync(join(dist, 'index.d.ts'), 'export {};\n');
    assert.throws(() => measureBundle({ id: 'b', load: 'pkg', dist, gzipLevel: 9 }), /was the package built/);
  });
});

describe('median', () => {
  it('takes the middle value of an odd count and the mean of the two middle values otherwise', () => {
    assert.equal(median([5, 1, 3, 2, 4]), 3);
    assert.equal(median([4, 1, 3, 2]), 2.5);
  });
});
