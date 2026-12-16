import { describe, expect, it } from 'vitest';
import { renderMarkdown, Report, CaseReport } from '../src/report.js';

const base: Report = {
  version: 1, mode: 'agent', model: 'claude-sonnet-5-5',
  run: { folder: '/r', id: '20261213-181136', build: 'second' },
  source: { folder: '/s', since: 'abc', head: 'def' },
  cases: [], notTriaged: [],
};
const good: CaseReport = {
  scenario: 'greet', status: 'FAIL', class: 'GOLDEN_OUTDATED', confidence: 'high',
  cause: 'Commit 3f2a1c9 renamed the button from Greet to Say hello.',
  action: { kind: 'approve', detail: 'Approve s003 and s004 of greet.' },
  steps: [
    { id: 's003', status: 'FAIL', reading: 'The button text changed as the commit states.' },
    { id: 's004', status: 'FAIL', reading: 'The same difference stays on the screen.' },
  ],
  evidence: [
    { root: 'session', file: 'runs/20261213-181136/greet/run-result.json', line: 412,
      quote: 'CHANGED [#demo.frame]/#demo.greet .text: expected="Greet" actual="Say hello"',
      says: 'The only difference is the button text.', verified: true },
    { root: 'input', file: 'changes.log', line: 3, quote: 'Greet button reads Say hello',
      says: 'The commit states the change.', verified: true },
  ],
  issueDraft: null, turns: 9, durationMs: 41200, costUsd: 0.07, error: null,
};
const info = new Map([
  ['greet/s003', { status: 'FAIL' as const, action: 'CLICK demo.greet' }],
  ['greet/s004', { status: 'FAIL' as const, action: 'SET_TEXT demo.name' }],
]);
const example = `## greet — FAIL (2 failed steps)
Class:  GOLDEN_OUTDATED (confidence high)
Cause:  Commit 3f2a1c9 renamed the button from Greet to Say hello.
Action: approve — Approve s003 and s004 of greet.
Steps:
- s003 FAIL (CLICK demo.greet): The button text changed as the commit states.
- s004 FAIL (SET_TEXT demo.name): The same difference stays on the screen.
Evidence:
1. runs/20261213-181136/greet/run-result.json:412
   > CHANGED [#demo.frame]/#demo.greet .text: expected="Greet" actual="Say hello"
   The only difference is the button text.
2. input/changes.log:3
   > Greet button reads Say hello
   The commit states the change.
`;

describe('renderMarkdown', () => {
  it('the markdown of one case equals the example of the design', () => {
    expect(renderMarkdown({ ...base, cases: [good] }, info)).toContain(example);
  });
  it('an unverified entry has the mark (not verified)', () => {
    const c = { ...good, evidence: [{ ...good.evidence![1], verified: false }] };
    const md = renderMarkdown({ ...base, cases: [c] }, info);
    expect(md).toContain('1. input/changes.log:3 (not verified)');
  });
  it('a case with an error shows the error and no class', () => {
    const c: CaseReport = { scenario: 'greet', status: 'ERROR', turns: 0, durationMs: 1, costUsd: null, error: 'model: timeout' };
    const md = renderMarkdown({ ...base, cases: [c] }, info);
    expect(md).toContain('## greet — ERROR (2 failed steps)');
    expect(md).toContain('Error: model: timeout');
    expect(md).not.toContain('Class:');
  });
  it('a run case has its id and the run error in the heading, and a Scenarios line (I-2)', () => {
    const c: CaseReport = { scenario: 'run', status: 'NOT_RUN', runError: 'not run: before failed', scenarios: ['a', 'b'],
      turns: 0, durationMs: 1, costUsd: null, error: 'answer: no JSON answer' };
    const md = renderMarkdown({ ...base, cases: [c] }, new Map());
    expect(md).toContain('## run — not run: before failed\nScenarios: a, b\nError: answer: no JSON answer\n');
  });
  it('the step status comes from the run, not from the answer', () => {
    const c = { ...good, steps: [{ id: 's003', status: 'PASS' as const, reading: 'r' }] };
    expect(renderMarkdown({ ...base, cases: [c] }, info)).toContain('- s003 FAIL (CLICK demo.greet): r');
  });
  it('an evidence path outside its root is shown as written, without the root name', () => {
    const c = { ...good, evidence: [{ ...good.evidence![1], file: '/abs/x.log', verified: false, line: null }] };
    expect(renderMarkdown({ ...base, cases: [c] }, info)).toContain('1. /abs/x.log (not verified)');
  });
  it('a not triaged run case names its scenarios', () => {
    const md = renderMarkdown({ ...base, notTriaged: [{ scenario: 'run-2', reason: 'more than --max-scenarios', scenarios: ['x', 'y'] }] }, new Map());
    expect(md).toContain('- run-2 (x, y): more than --max-scenarios');
  });
  it('no case says No failed scenario.', () => {
    expect(renderMarkdown(base, new Map())).toContain('No failed scenario.');
  });
  it('a REAL_BUG case shows the issue draft', () => {
    const c: CaseReport = { ...good, class: 'REAL_BUG', issueDraft: '### Summary\nThe greeting is wrong.' };
    const md = renderMarkdown({ ...base, cases: [c] }, info);
    expect(md).toContain('Issue draft:\n### Summary\nThe greeting is wrong.\n');
    expect(md.indexOf('Issue draft:')).toBeGreaterThan(md.indexOf('2. input/changes.log'));
    expect(renderMarkdown({ ...base, cases: [good] }, info)).not.toContain('Issue draft:');
  });
  it('the heading uses the true count of failed steps', () => {
    expect(renderMarkdown({ ...base, cases: [{ ...good, failedSteps: 8 }] }, info)).toContain('## greet — FAIL (8 failed steps)');
    expect(renderMarkdown({ ...base, cases: [{ ...good, failedSteps: 1 }] }, info)).toContain('## greet — FAIL (1 failed step)\n');
  });
  it('an application start case has no parenthesis', () => {
    const c: CaseReport = { scenario: '(application start)', status: 'ERROR', failedSteps: 0, turns: 0, durationMs: 1, costUsd: null, error: 'x' };
    expect(renderMarkdown({ ...base, cases: [c] }, new Map())).toContain('## (application start) — ERROR\n');
  });
});
