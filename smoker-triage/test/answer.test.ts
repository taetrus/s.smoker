import { describe, expect, it } from 'vitest';
import { checkAnswer, lastJsonObject } from '../src/answer.js';
import { Case } from '../src/cases.js';

const sc: Case = { kind: 'scenario', id: 'greet', scenario: { key: 'greet', dir: 'greet', name: 'greet', status: 'FAIL' } };
const runCase: Case = { kind: 'run', id: 'run', error: 'x', scenarios: [] };
const good = (): Record<string, unknown> => ({
  class: 'GOLDEN_OUTDATED', confidence: 'high', cause: 'The button was renamed.',
  action: { kind: 'approve', detail: 'Approve s003 and s004.' },
  steps: [{ id: 's003', status: 'FAIL', reading: 'text changed' }, { id: 's004', status: 'FAIL', reading: 'same' }],
  evidence: [{ root: 'input', file: 'changes.log', quote: 'Greet button reads Say hello', says: 'commit', line: 7, verified: true }],
  issueDraft: null,
});
const IDS = ['s003', 's004'];

describe('checkAnswer', () => {
  it('a valid answer passes', () => {
    const r = checkAnswer(good(), sc, IDS);
    expect('answer' in r && r.answer.class).toBe('GOLDEN_OUTDATED');
    // the wrapper sets line and verified, not the model
    expect('answer' in r && r.answer.evidence[0]).toEqual({ root: 'input', file: 'changes.log', line: null, quote: 'Greet button reads Say hello', says: 'commit' });
  });
  it('a missing cause is refused with its field name', () => {
    const a = good(); delete a.cause;
    expect(checkAnswer(a, sc, IDS)).toEqual({ error: expect.stringMatching(/^answer: cause: /) });
  });
  it('a wrong class is refused', () => {
    expect(checkAnswer({ ...good(), class: 'BUG' }, sc, IDS)).toEqual({ error: expect.stringMatching(/^answer: class: /) });
  });
  it('a wrong confidence and a wrong action kind are refused', () => {
    expect(checkAnswer({ ...good(), confidence: 'sure' }, sc, IDS)).toEqual({ error: expect.stringMatching(/^answer: confidence: /) });
    expect(checkAnswer({ ...good(), action: { kind: 'x', detail: 'd' } }, sc, IDS)).toEqual({ error: expect.stringMatching(/^answer: action\.kind: /) });
  });
  it('an issue draft on GOLDEN_OUTDATED is refused', () => {
    expect(checkAnswer({ ...good(), issueDraft: '# bug' }, sc, IDS)).toEqual({ error: expect.stringMatching(/^answer: issueDraft: /) });
  });
  it('REAL_BUG without an issue draft is refused', () => {
    expect(checkAnswer({ ...good(), class: 'REAL_BUG' }, sc, IDS)).toEqual({ error: expect.stringMatching(/^answer: issueDraft: /) });
    expect('answer' in checkAnswer({ ...good(), class: 'REAL_BUG', issueDraft: '# bug' }, sc, IDS)).toBe(true);
  });
  it('a step list without s004 is refused', () => {
    const a = good(); (a.steps as unknown[]).pop();
    expect(checkAnswer(a, sc, IDS)).toEqual({ error: expect.stringMatching(/^answer: steps: .*s004/) });
  });
  it('a step named twice or not failed is refused', () => {
    const a = good(); (a.steps as unknown[]).push({ id: 's003', status: 'FAIL', reading: 'r' });
    expect('error' in checkAnswer(a, sc, IDS)).toBe(true);
    const b = good(); (b.steps as unknown[]).push({ id: 's009', status: 'FAIL', reading: 'r' });
    expect('error' in checkAnswer(b, sc, IDS)).toBe(true);
  });
  it('an empty issue draft on a class other than REAL_BUG counts as null', () => {
    const r = checkAnswer({ ...good(), issueDraft: '' }, sc, IDS);
    expect('answer' in r && r.answer.issueDraft).toBeNull();
    const w = checkAnswer({ ...good(), issueDraft: '  \n' }, sc, IDS);
    expect('answer' in w && w.answer.issueDraft).toBeNull();
  });
  it('a real failed step that the case file does not show is dropped, not refused (I-6)', () => {
    const a = good(); (a.steps as unknown[]).push({ id: 's009', status: 'FAIL', reading: 'r' });
    const r = checkAnswer(a, sc, IDS, ['s009']);
    expect('answer' in r && r.answer.steps.map((x) => x.id)).toEqual(['s003', 's004']);
    expect('error' in checkAnswer(a, sc, IDS, [])).toBe(true);
    const b = good(); (b.steps as unknown[]).shift();
    expect(checkAnswer(b, sc, IDS, ['s009'])).toEqual({ error: expect.stringMatching(/s003 is missing/) });
  });
  it('a run case with steps is refused', () => {
    expect(checkAnswer(good(), runCase, [])).toEqual({ error: expect.stringMatching(/^answer: steps: /) });
    expect('answer' in checkAnswer({ ...good(), steps: [] }, runCase, [])).toBe(true);
  });
  it('a non-object is refused', () => {
    expect('error' in checkAnswer(null, sc, IDS)).toBe(true);
    expect('error' in checkAnswer([], sc, IDS)).toBe(true);
  });
});

describe('lastJsonObject', () => {
  it('the last fenced block wins', () => {
    expect(lastJsonObject('a\n```json\n{"n":1}\n```\ntext\n```json\n{"n":2}\n```\n')).toEqual({ n: 2 });
  });
  it('prose around a bare object still parses', () => {
    expect(lastJsonObject('Here: {"a":{"b":"}"}} done {"x":1} bye')).toEqual({ x: 1 });
    expect(lastJsonObject('Here is it: {"a":{"b":"}"}} done.')).toEqual({ a: { b: '}' } });
  });
  it('text without JSON gives null', () => {
    expect(lastJsonObject('nothing {here')).toBeNull();
    expect(lastJsonObject('')).toBeNull();
  });
});
