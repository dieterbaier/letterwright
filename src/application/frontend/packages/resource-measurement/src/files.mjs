// Reads the reviewed files under src/quality/resources and checks JSON against
// their schemas (ADR-027, "Baseline and budgets").
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import Ajv2020 from 'ajv/dist/2020.js';

export const qualityDir = resolve(
  dirname(fileURLToPath(import.meta.url)),
  '../../../../../quality/resources',
);

export function readJson(path) {
  return JSON.parse(readFileSync(path, 'utf8'));
}

const ajv = new Ajv2020({ allErrors: true, strict: true });
ajv.addSchema(readJson(resolve(qualityDir, 'comparability.schema.json')), 'comparability.schema.json');
ajv.addSchema(readJson(resolve(qualityDir, 'budgets.schema.json')), 'budgets.schema.json');
ajv.addSchema(readJson(resolve(qualityDir, 'result.schema.json')), 'result.schema.json');

/**
 * Returns the list of schema violations of a document, empty when it is valid.
 * @param {'budgets' | 'comparability' | 'result'} kind
 */
export function schemaErrors(kind, document) {
  const validate = ajv.getSchema(`${kind}.schema.json`);
  if (validate(document)) return [];
  return validate.errors.map((e) => `${kind}${e.instancePath} ${e.message}`);
}
