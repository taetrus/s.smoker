import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { buildCaseFile } from '../src/caseFile.js';
import { Case } from '../src/cases.js';
import { readRunFolder } from '../src/runFolder.js';
import { RunFolder } from '../src/types.js';

const fx = (n: string) => path.join(import.meta.dirname, 'fixtures', n);
const ctx = { source: '/src', out: '/out', hasChanges: false };
const sc = (r: RunFolder): Case => ({ kind: 'scenario', id: 'greet', scenario: r.job.scenarios[0] });

/** A run folder in a temp dir: one scenario `greet` with the given steps. */
function tmpRun(steps: unknown[], job: Record<string, unknown> = {}): RunFolder {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'case-'));
  const dir = path.join(root, 'r1');
  fs.mkdirSync(path.join(dir, 'greet'), { recursive: true });
  fs.writeFileSync(path.join(dir, 'job-result.json'), JSON.stringify({
    version: 1, startedAt: 1, finishedAt: 2, scenarios: [{ key: 'greet', dir: 'greet', name: 'greet', status: 'FAIL' }], ...job,
  }));
  fs.writeFileSync(path.join(dir, 'greet', 'run-result.json'), JSON.stringify({ scenarioName: 'greet', status: 'FAIL', steps }));
  return readRunFolder(dir);
}
const fail = (id: string, extra: Record<string, unknown> = {}) => ({ stepId: id, stepName: `n${id}`, status: 'FAIL', ...extra });

describe('buildCaseFile', () => {
  const r = readRunFolder(fx('session-a/runs/20261203-100000'));
  const text = buildCaseFile(r, sc(r), ctx);
  it('has the headings in order', () => {
    const idx = ['# Case greet', '## Run', '## Scenario', '## Failed steps', '## History', '## Paths'].map((h) => text.indexOf(h));
    expect(idx.every((i) => i >= 0)).toBe(true);
    expect([...idx].sort((a, b) => a - b)).toEqual(idx);
  });
  it('two failed steps show both with action, error and differences', () => {
    expect(text).toContain('### Step s003');
    expect(text).toContain('### Step s004');
    expect(text).toContain('- action: CLICK demo.greet -');
    expect(text).toContain('- action: CLICK demo.menu.about -');
    expect(text).toContain('expected="Merhaba Kerem"');
    expect(text).toContain('REMOVED [#demo.frame]/#demo.about');
  });
  it('attempts come from suite-result.json', () => {
    expect(text).toContain('- attempts: 1');
    expect(text).toContain('- build: -');
  });
  it('old fields give dashes, not a crash', () => {
    expect(text).toContain('first line: 10:00:00.100 ERROR demo - greet failed');
    expect(text).toContain('text: -');
    expect(text).toContain('- warnings: -');
    const old = tmpRun([fail('s1', { logHits: [{ timestamp: 1, source: 'stderr', line: 'x', text: null }] })]);
    const t = buildCaseFile(old, sc(old), ctx);
    expect(t).toContain('- attempts: -');
    expect(t).toContain('- action: -');
  });
  it('a null dir gives a case without run-result path', () => {
    const run = tmpRun([]);
    const c: Case = { kind: 'scenario', id: 'application-start', scenario: { key: '(application start)', dir: null, name: 'x', status: 'ERROR', error: 'no window' } };
    const t = buildCaseFile(run, c, ctx);
    expect(t).toContain('- run-result.json: -');
    expect(t).toContain('- error: no window');
  });
  it('45 differences show 40 and the line (5 more not shown)', () => {
    const run = tmpRun([fail('s1', { differences: Array.from({ length: 45 }, (_, i) => `DIFF${i}`) })]);
    const t = buildCaseFile(run, sc(run), ctx);
    expect(t).toContain('DIFF39');
    expect(t).not.toContain('DIFF40');
    expect(t).toContain('(5 more not shown)');
  });
  it('a thread dump shows 60 lines', () => {
    const run = tmpRun([{ ...fail('s1'), status: 'ERROR', threadDump: Array.from({ length: 80 }, (_, i) => `T${i}`).join('\n') }]);
    const t = buildCaseFile(run, sc(run), ctx);
    expect(t).toContain('T59');
    expect(t).not.toContain('T60\n');
    expect(t).toContain('(20 more not shown)');
  });
  it('a log hit shows its source, first line and at most 50 lines of text', () => {
    const text80 = Array.from({ length: 80 }, (_, i) => `L${i}`).join('\n');
    const run = tmpRun([fail('s1', { logHits: [{ timestamp: 1, source: 'file:demo.log', line: 'FIRST', text: text80 }] })]);
    const t = buildCaseFile(run, sc(run), ctx);
    expect(t).toContain('- source: file:demo.log');
    expect(t).toContain('first line: FIRST');
    expect(t).toContain('L49');
    expect(t).not.toContain('L50\n');
    expect(t).toContain('(30 more not shown)');
  });
  it('six failed steps show five and (1 more not shown)', () => {
    const run = tmpRun(['s1', 's2', 's3', 's4', 's5', 's6'].map((i) => fail(i)));
    const t = buildCaseFile(run, sc(run), ctx);
    expect(t).toContain('### Step s5');
    expect(t).not.toContain('### Step s6');
    expect(t).toContain('(1 more not shown)');
  });
  it('the .shared folder shows when it exists', () => {
    const run = tmpRun([fail('s1')]);
    expect(buildCaseFile(run, sc(run), ctx)).toContain('- shared folder: -');
    fs.mkdirSync(path.join(run.dir, 'greet.shared'));
    expect(buildCaseFile(run, sc(run), ctx)).toContain(`- shared folder: ${path.join(run.dir, 'greet.shared')}`);
  });
  it('a run case shows commandErrors and the command log paths', () => {
    const run = readRunFolder(fx('run-cmd'));
    const c: Case = { kind: 'run', id: 'run', error: 'not run: before command failed', scenarios: run.job.scenarios };
    const t = buildCaseFile(run, c, ctx);
    expect(t).toContain('## Run failure');
    expect(t).not.toContain('## Scenario');
    expect(t).toContain('before: exit code 1');
    expect(t).toContain(path.join(run.dir, 'before-1.log'));
    expect(t).toContain('- build: second');
  });
  it('the change files show with hasChanges', () => {
    const t = buildCaseFile(r, sc(r), { source: '/src', out: '/out', hasChanges: true });
    expect(t).toContain(path.join('/out', 'input', 'changes.diff'));
    const r2 = readRunFolder(fx('session-a/runs/20261202-100000'));
    expect(buildCaseFile(r2, sc(r2), ctx)).toContain(path.join(r2.dir, 'app-output-1.log'));
  });
  it('a start time of 0 shows a dash', () => {
    expect(buildCaseFile(tmpRun([fail('s1')], { startedAt: 0 }), { kind: 'scenario', id: 'greet', scenario: { key: 'greet', dir: 'greet', name: 'greet', status: 'FAIL' } }, ctx))
      .toContain('- started: -\n');
  });
});
