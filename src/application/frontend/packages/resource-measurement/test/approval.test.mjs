import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { collectApprovals, parseApproval } from '../src/approval.mjs';
import { HEAD } from './fixtures.mjs';

const OWNER = 'owner';
const comment = (fields, author = OWNER) => ({
  author,
  body: [
    'Looked at the numbers.',
    '',
    `resource-approval: ${fields.kind ?? 'accepted-regression'}`,
    `head: ${fields.head ?? HEAD}`,
    `metrics: ${fields.metrics ?? 'm.one, m.two'}`,
    `reason: ${fields.reason ?? 'QG-001 accessibility needs the extra landmark markup'}`,
  ].join('\n'),
});
const label = { present: true, actor: OWNER, permission: 'admin' };
const collect = (comments, labelState = label) => collectApprovals({ owner: OWNER, head: HEAD, comments, label: labelState });

describe('parseApproval', () => {
  it('reads kind, head, metrics and reason', () => {
    assert.deepEqual(parseApproval(comment({}).body), {
      kind: 'accepted-regression',
      head: HEAD,
      metrics: ['m.one', 'm.two'],
      reason: 'QG-001 accessibility needs the extra landmark markup',
    });
  });

  it('ignores ordinary comments and unknown kinds', () => {
    assert.equal(parseApproval('LGTM'), null);
    assert.equal(parseApproval(comment({ kind: 'please-merge' }).body), null);
  });
});

describe('collectApprovals', () => {
  it('accepts the owner’s comment for the head commit together with the label', () => {
    const approvals = collect([comment({})]);
    assert.deepEqual(approvals.regression.metrics, ['m.one', 'm.two']);
    assert.deepEqual(approvals.notes, []);
  });

  it('ignores a comment of another account', () => {
    const approvals = collect([comment({}, 'agent')]);
    assert.equal(approvals.regression, null);
    assert.match(approvals.notes[0], /only the owner's account/);
  });

  it('ignores a comment for another head commit, so a new commit voids the approval', () => {
    assert.equal(collect([comment({ head: 'c'.repeat(40) })]).regression, null);
  });

  it('needs a reason that names a higher-ranked quality goal', () => {
    const approvals = collect([comment({ reason: 'QG-006 is not that important here' })]);
    assert.equal(approvals.regression, null);
    assert.match(approvals.notes[0], /QG-001, QG-002 or QG-004/);
  });

  it('lifts nothing without the label', () => {
    const approvals = collect([comment({})], { present: false });
    assert.equal(approvals.regression, null);
    assert.match(approvals.notes[0], /without the label/);
  });

  it('lifts nothing when the label was set without admin permission', () => {
    assert.equal(collect([comment({})], { present: true, actor: 'someone', permission: 'write' }).regression, null);
  });

  it('says so when the label is set without a valid comment', () => {
    assert.match(collect([]).notes[0], /no valid approval comment/);
  });

  it('takes a rebaselining approval without the label and without a quality goal', () => {
    const approvals = collect([comment({ kind: 'rebaselining', reason: 'Node 24.16 in the measuring platform' })], {
      present: false,
    });
    assert.equal(approvals.rebaselining.reason, 'Node 24.16 in the measuring platform');
  });

  it('uses the latest valid approval of a kind', () => {
    const approvals = collect([comment({ metrics: 'm.one' }), comment({ metrics: 'm.one, m.two, m.three' })]);
    assert.deepEqual(approvals.regression.metrics, ['m.one', 'm.two', 'm.three']);
  });
});
