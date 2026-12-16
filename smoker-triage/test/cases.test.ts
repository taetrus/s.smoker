import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { caseId, selectCases } from '../src/cases.js';
import { readRunFolder } from '../src/runFolder.js';
import { JobScenario, RunFolder } from '../src/types.js';

const fx = (n: string) => path.join(import.meta.dirname, 'fixtures', n);
const sc = (key: string, status: JobScenario['status'], error?: string): JobScenario =>
  ({ key, dir: key, name: key, status, error });
const run = (scenarios: JobScenario[]): RunFolder =>
  ({ dir: '/x', id: 'x', job: { version: 1, startedAt: 1, finishedAt: 2, scenarios }, suite: null, session: null });

describe('selectCases', () => {
  it('a FAIL, an ERROR and a HANG are cases, PASS NO_GOLDEN SKIPPED are not', () => {
    const r = run([sc('a', 'FAIL'), sc('b', 'ERROR', 'boom'), sc('c', 'HANG'), sc('d', 'PASS'), sc('e', 'NO_GOLDEN'), sc('f', 'SKIPPED')]);
    const { cases, notTriaged } = selectCases(r, 5);
    expect(cases.map((c) => c.id)).toEqual(['a', 'b', 'c']);
    expect(notTriaged).toEqual([]);
  });
  it('not run errors with one text make one run case', () => {
    const { cases } = selectCases(readRunFolder(fx('run-notrun')), 5);
    expect(cases).toHaveLength(1);
    expect(cases[0]).toMatchObject({ kind: 'run', id: 'run' });
    expect(cases[0].kind === 'run' && cases[0].scenarios).toHaveLength(3);
  });
  it('two not run texts make run and run-2', () => {
    const { cases } = selectCases(run([sc('a', 'ERROR', 'not run: x'), sc('b', 'ERROR', 'not run: y'), sc('c', 'ERROR', 'not run: x')]), 5);
    expect(cases.map((c) => c.id)).toEqual(['run', 'run-2']);
  });
  it('the application start entry is a scenario case with id application-start and dir null', () => {
    const { cases } = selectCases(readRunFolder(fx('run-appstart')), 5);
    expect(cases.map((c) => c.id)).toEqual(['application-start', 'run']);
    expect(cases[0].kind === 'scenario' && cases[0].scenario.dir).toBeNull();
  });
  it('a stopped run gives no case and one notTriaged entry', () => {
    const r = selectCases(readRunFolder(fx('run-stopped')), 5);
    expect(r.cases).toEqual([]);
    expect(r.notTriaged).toEqual([{ scenario: '(run)', reason: 'the run was stopped' }]);
  });
  it('max-scenarios 1 moves the second case to notTriaged with its reason', () => {
    const r = selectCases(run([sc('a', 'FAIL'), sc('b', 'FAIL')]), 1);
    expect(r.cases.map((c) => c.id)).toEqual(['a']);
    expect(r.notTriaged).toEqual([{ scenario: 'b', reason: 'more than --max-scenarios' }]);
  });
  it('case ids are safe folder names', () => {
    expect(caseId('a/b')).toBe('a_b');
    expect(caseId('..')).toBe('_');
    expect(caseId('(run)')).toBe('_run_');
    expect(caseId('(application start)')).toBe('application-start');
  });
});
