import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { Case } from '../src/cases.js';
import { failedStepIds, historyLines } from '../src/history.js';
import { readRunFolder } from '../src/runFolder.js';
import { JobScenario, RunFolder } from '../src/types.js';

const fx = (n: string) => path.join(import.meta.dirname, 'fixtures', n);
const caseOf = (r: RunFolder): Case => ({ kind: 'scenario', id: 'greet', scenario: r.job.scenarios[0] });

describe('historyLines', () => {
  it('three runs give three lines, the newest last', () => {
    const r = readRunFolder(fx('session-a/runs/20261203-100000'));
    const lines = historyLines(r, caseOf(r)).filter((l) => !l.startsWith(' '));
    expect(lines).toHaveLength(3);
    expect(lines[0]).toMatch(/^20261201-100000 /);
    expect(lines[2]).toContain('(this run)');
    expect(lines[2]).toMatch(/^20261203-100000 /);
  });
  it('letters follow the statuses', () => {
    const r = readRunFolder(fx('session-a/runs/20261203-100000'));
    const lines = historyLines(r, caseOf(r)).filter((l) => !l.startsWith(' '));
    expect(lines[0]).toContain('20261201-100000 P s003=P s004=P');
    expect(lines[1]).toContain('20261202-100000 F s003=F s004=F');
    expect(lines[2]).toContain('locale=en-US timeZone=UTC java=21.0.13.1');
  });
  it('an absent step gives a dash', () => {
    const r = readRunFolder(fx('session-a/runs/20261203-100000'));
    const c: Case = { kind: 'scenario', id: 'other', scenario: { key: 'other', dir: null, name: 'other', status: 'FAIL' } };
    expect(historyLines(r, c)[0]).toContain('20261201-100000 -');
  });
  it('a failed history run shows its first difference lines', () => {
    const r = readRunFolder(fx('session-a/runs/20261203-100000'));
    const lines = historyLines(r, caseOf(r));
    const i = lines.findIndex((l) => l.startsWith('20261202-100000'));
    expect(lines[i + 1]).toMatch(/^ {4}CHANGED /);
    expect(lines[i + 2]).toMatch(/^ {4}REMOVED /);
    expect(lines[i + 3]).toMatch(/^20261203-100000/);
  });
  it('at most 5 difference lines for a run', () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'hist-'));
    mk(root, '20261201-100000', 'FAIL', 9);
    const r = readRunFolder(path.join(root, 'runs', '20261201-100000'));
    const lines = historyLines(r, caseOf(r));
    expect(lines.filter((l) => l.startsWith('    '))).toHaveLength(5);
  });
  it('a null build gives build=- and a build path gives its last part', () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'hist-'));
    mk(root, '20261201-100000', 'PASS', 0, '/work/builds/second');
    mk(root, '20261202-100000', 'PASS', 0, null);
    const r = readRunFolder(path.join(root, 'runs', '20261202-100000'));
    const lines = historyLines(r, caseOf(r));
    expect(lines[0]).toContain('build=second');
    expect(lines[1]).toContain('build=-');
  });
  it('the step columns are the failed steps that the case file shows: at most 5 (I-6)', () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'hist-'));
    mk(root, '20261201-100000', 'FAIL', 0);
    const rr = path.join(root, 'runs', '20261201-100000', 'greet', 'run-result.json');
    const steps = Array.from({ length: 7 }, (_, i) => ({ stepId: `s${i + 1}`, stepName: 'n', status: 'FAIL' }));
    fs.writeFileSync(rr, JSON.stringify({ scenarioName: 'greet', status: 'FAIL', steps }));
    const r = readRunFolder(path.join(root, 'runs', '20261201-100000'));
    expect(failedStepIds(r, caseOf(r))).toEqual(['s1', 's2', 's3', 's4', 's5']);
    expect(historyLines(r, caseOf(r))[0]).toMatch(/ s5=F build=/);
    expect(historyLines(r, caseOf(r))[0]).not.toContain('s6=');
  });
  it('no session gives no lines', () => {
    const r = readRunFolder(fx('run-cmd'));
    expect(historyLines(r, { kind: 'run', id: 'run', error: 'x', scenarios: [] })).toEqual([]);
  });
  it('more than 20 runs keeps the newest 20', () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'hist-'));
    for (let i = 1; i <= 25; i++) mk(root, `202612${String(i).padStart(2, '0')}-100000`, 'PASS', 0);
    const r = readRunFolder(path.join(root, 'runs', '20261225-100000'));
    const lines = historyLines(r, caseOf(r));
    expect(lines).toHaveLength(20);
    expect(lines[0]).toMatch(/^20261206-/);
  });
  it('a damaged older run gives a damaged line and the triage goes on', () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'hist-'));
    mk(root, '20261201-100000', 'PASS', 0);
    mk(root, '20261202-100000', 'PASS', 0);
    fs.writeFileSync(path.join(root, 'runs', '20261201-100000', 'job-result.json'), '{not json');
    const r = readRunFolder(path.join(root, 'runs', '20261202-100000'));
    const lines = historyLines(r, caseOf(r));
    expect(lines[0]).toBe('20261201-100000 (damaged job-result.json)');
    expect(lines[1]).toContain('(this run)');
  });
  it('an older run without scenarios gives dashes', () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'hist-'));
    mk(root, '20261201-100000', 'PASS', 0);
    mk(root, '20261202-100000', 'FAIL', 0);
    fs.writeFileSync(path.join(root, 'runs', '20261201-100000', 'job-result.json'), '{"version":1,"startedAt":1,"finishedAt":2}');
    const r = readRunFolder(path.join(root, 'runs', '20261202-100000'));
    const lines = historyLines(r, caseOf(r));
    expect(lines[0]).toMatch(/^20261201-100000 - s1=- /);
  });
  it('the window ends at the present run', () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), 'hist-'));
    for (let i = 1; i <= 25; i++) mk(root, `202612${String(i).padStart(2, '0')}-100000`, 'PASS', 0);
    const r = readRunFolder(path.join(root, 'runs', '20261222-100000'));
    const lines = historyLines(r, caseOf(r));
    expect(lines).toHaveLength(20);
    expect(lines[0]).toMatch(/^20261203-/);
    expect(lines[19]).toMatch(/^20261222-.*\(this run\)$/);
  });
});

export function mk(root: string, id: string, status: string, diffs: number, build: string | null = null): void {
  const dir = path.join(root, 'runs', id);
  fs.mkdirSync(path.join(dir, 'greet'), { recursive: true });
  fs.writeFileSync(path.join(root, 'session.json'), '{}');
  fs.writeFileSync(path.join(root, 'suite.json'), '{"scenarios":["scenarios"]}');
  const sc: JobScenario = { key: 'greet', dir: 'greet', name: 'greet', status: status as JobScenario['status'], steps: [{ id: 's1', name: 'n', status: status as JobScenario['status'] }] };
  fs.writeFileSync(path.join(dir, 'job-result.json'), JSON.stringify({ version: 1, startedAt: 1, finishedAt: 2, build, scenarios: [sc] }));
  fs.writeFileSync(path.join(dir, 'greet', 'run-result.json'), JSON.stringify({
    scenarioName: 'greet', status, steps: [{ stepId: 's1', stepName: 'n', status, differences: Array.from({ length: diffs }, (_, i) => `D${i}`) }],
  }));
}
