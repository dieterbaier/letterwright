// Approvals of the owner in a pull request (ADR-029, option L1).
//
// An approval is a pull request comment of the owner's account with one line
// per field:
//
//   resource-approval: accepted-regression
//   head: <full SHA of the head commit>
//   metrics: <metric id>, <metric id>
//   reason: <reason; for accepted-regression naming QG-001, QG-002 or QG-004>
//
// The kind is `accepted-regression` or `rebaselining`. A comment for another
// head commit does not count; a new commit therefore voids every approval.

export const LABEL = 'accepted-regression';
const KINDS = new Set(['accepted-regression', 'rebaselining']);
const HIGHER_RANKED_GOAL = /\bQG-00[124]\b/;

/** Reads the fields of a structured comment, or null if it is none. */
export function parseApproval(body) {
  const fields = {};
  for (const line of body.split(/\r?\n/)) {
    const match = /^\s*(resource-approval|head|metrics|reason)\s*:\s*(.*?)\s*$/.exec(line);
    if (match && !(match[1] in fields)) fields[match[1]] = match[2];
  }
  if (!KINDS.has(fields['resource-approval'])) return null;
  return {
    kind: fields['resource-approval'],
    head: fields.head ?? '',
    metrics: (fields.metrics ?? '').split(',').map((m) => m.trim()).filter(Boolean),
    reason: fields.reason ?? '',
  };
}

/**
 * Collects the valid approvals of a pull request.
 *
 * @param {object} input
 * @param {string} input.owner     login of the owner's account
 * @param {string} input.head      full SHA of the head commit under test
 * @param {{author: string, body: string}[]} input.comments  in chronological order
 * @param {{present: boolean, actor?: string, permission?: string}} input.label
 *        the label accepted-regression, who set it last and their permission
 * @returns {{regression: object | null, rebaselining: object | null, notes: string[]}}
 */
export function collectApprovals({ owner, head, comments, label }) {
  const notes = [];
  const latest = { 'accepted-regression': null, rebaselining: null };
  for (const comment of comments) {
    const approval = parseApproval(comment.body);
    if (!approval) continue;
    if (comment.author !== owner) {
      notes.push(`Approval comment of ${comment.author} ignored: only the owner's account ${owner} approves.`);
      continue;
    }
    if (approval.head !== head) {
      notes.push(`Approval (${approval.kind}) for ${approval.head || 'no commit'} ignored: the head commit is ${head}.`);
      continue;
    }
    if (approval.metrics.length === 0 || approval.reason === '') {
      notes.push(`Approval (${approval.kind}) ignored: it names no metric or no reason.`);
      continue;
    }
    if (approval.kind === 'accepted-regression' && !HIGHER_RANKED_GOAL.test(approval.reason)) {
      notes.push('Approval (accepted-regression) ignored: the reason names none of QG-001, QG-002 or QG-004.');
      continue;
    }
    latest[approval.kind] = approval;
  }

  let regression = latest['accepted-regression'];
  if (regression) {
    if (!label.present) {
      notes.push(`Approval (accepted-regression) without the label ${LABEL}; it lifts nothing.`);
      regression = null;
    } else if (label.permission !== 'admin') {
      notes.push(`The label ${LABEL} was set by ${label.actor ?? 'an unknown account'} without admin permission; it lifts nothing.`);
      regression = null;
    }
  } else if (label.present) {
    notes.push(`The label ${LABEL} is set, but no valid approval comment for ${head} exists; it lifts nothing.`);
  }
  return { regression, rebaselining: latest.rebaselining, notes };
}
