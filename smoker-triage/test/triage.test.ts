import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { main } from '../src/cli.js';
import { ModelCall, ModelReply, ModelRequest } from '../src/model.js';
import { triage, TriageOptions } from '../src/triage.js';

const fx = (n: string) => path.join(import.meta.dirname, 'fixtures', n);
const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), 'tri-'));

function tree(root: string): Record<string, string> {
  const out: Record<string, string> = {};
  const walk = (d: string) => {
    for (const n of fs.readdirSync(d).sort()) {
      const p = path.join(d, n);
      if (fs.statSync(p).isDirectory()) walk(p);
      else out[path.relative(root, p)] = crypto.createHash('sha256').update(fs.readFileSync(p)).digest('hex');
    }
  };
  walk(root);
  return out;
}

const QUOTE = 'CHANGED [#demo.frame]/#demo.result .text: expected="Merhaba Kerem" actual="Hello Kerem"';
const goodAnswer = {
  class: 'GOLDEN_OUTDATED', confidence: 'high', cause: 'A change.',
  action: { kind: 'approve', detail: 'Approve s003.' },
  steps: [{ id: 's003', status: 'FAIL', reading: 'r' }, { id: 's004', status: 'FAIL', reading: 'r' }],
  evidence: [
    { root: 'session', file: 'runs/20261203-100000/greet/run-result.json', quote: QUOTE, says: 'the diff' },
    { root: 'input', file: 'greet/case.md', quote: 'no such text in the file at all', says: 'x' },
  ],
  issueDraft: null,
};
const reply = (raw: unknown, error: string | null = null): ModelReply =>
  ({ raw, text: '', turns: 3, durationMs: 10, costUsd: 0.01, error });

function setup() {
  const session = path.join(tmp(), 'session');
  fs.cpSync(fx('session-a'), session, { recursive: true });
  const source = tmp();
  fs.writeFileSync(path.join(source, 'Main.java'), 'class Main {}');
  const out = path.join(tmp(), 'out');
  const o: TriageOptions = {
    run: path.join(session, 'runs', '20261203-100000'), source, since: null, out, mode: 'agent', model: 'm',
    maxScenarios: 5, maxTurns: 30, ignoreUnfinished: false, timeoutMs: 1000,
  };
  return { session, source, out, o };
}

describe('triage', () => {
  it('a fake answer gives triage.json and triage.md, exit 0', async () => {
    const { o, out } = setup();
    const r = await triage(o, async () => reply(goodAnswer));
    expect(r.exitCode).toBe(0);
    const json = JSON.parse(fs.readFileSync(path.join(out, 'triage.json'), 'utf8'));
    expect(json.cases[0].class).toBe('GOLDEN_OUTDATED');
    expect(json.run.id).toBe('20261203-100000');
    expect(json.source.head).toBeNull();
    expect(fs.readFileSync(path.join(out, 'triage.md'), 'utf8')).toContain('## greet — FAIL (2 failed steps)');
    expect(fs.existsSync(path.join(out, 'input', 'greet', 'case.md'))).toBe(true);
  });
  it('the evidence check sets verified and line', async () => {
    const { o } = setup();
    const r = await triage(o, async () => reply(goodAnswer));
    const ev = r.report.cases[0].evidence!;
    expect(ev[0].verified).toBe(true);
    expect(ev[0].line).toBeGreaterThan(0);
    expect(ev[1].verified).toBe(false);
  });
  it('one invalid and one valid answer give exit 0, the invalid case has error', async () => {
    const { o, session } = setup();
    const rj = path.join(session, 'runs', '20261203-100000', 'job-result.json');
    const job = JSON.parse(fs.readFileSync(rj, 'utf8'));
    job.scenarios.push({ ...job.scenarios[0], key: 'other', name: 'other', dir: 'greet' });
    fs.writeFileSync(rj, JSON.stringify(job));
    let n = 0;
    const r = await triage(o, async () => (n++ === 0 ? reply(goodAnswer) : reply({ nope: 1 })));
    expect(r.exitCode).toBe(0);
    expect(r.report.cases.map((c) => c.error === null)).toEqual([true, false]);
    expect(r.report.cases[1].class).toBeUndefined();
  });
  it('only invalid answers give exit 1', async () => {
    const { o } = setup();
    const r = await triage(o, async () => reply(null, 'model: timeout'));
    expect(r.exitCode).toBe(1);
    expect(r.report.cases[0].error).toBe('model: timeout');
  });
  it('both modes get the same case.md', async () => {
    const a = setup();
    const reqs: ModelRequest[] = [];
    const spy: ModelCall = async (req) => { reqs.push(req); return reply(goodAnswer); };
    await triage(a.o, spy);
    const b = setup();
    await triage({ ...b.o, mode: 'single' }, spy);
    const caseA = fs.readFileSync(path.join(a.out, 'input', 'greet', 'case.md'), 'utf8');
    expect(reqs[0].prompt).toContain(path.join(a.out, 'input', 'greet', 'case.md'));
    expect(reqs[0].cwd).toBe(path.join(a.out, 'input'));
    expect(reqs[1].prompt).toContain(caseA.replaceAll(a.session, b.session).replaceAll(a.out, b.out).replaceAll(a.source, b.source));
    expect(reqs[1].mode).toBe('single');
  });
  it('the session and source trees have the same bytes after a triage', async () => {
    const { o, session, source } = setup();
    const before = [tree(session), tree(source)];
    await triage(o, async () => reply(goodAnswer));
    expect([tree(session), tree(source)]).toEqual(before);
  });
  it('no failed scenario gives exit 0 and the text No failed scenario.', async () => {
    const { o } = setup();
    const rj = path.join(o.run, 'job-result.json');
    const job = JSON.parse(fs.readFileSync(rj, 'utf8'));
    for (const s of job.scenarios) s.status = 'PASS';
    fs.writeFileSync(rj, JSON.stringify(job));
    const r = await triage(o, async () => reply(goodAnswer));
    expect(r.exitCode).toBe(0);
    expect(fs.readFileSync(path.join(o.out, 'triage.md'), 'utf8')).toContain('No failed scenario.');
  });
});

function io() {
  let so = '', se = '';
  return { stdout: { write: (s: string) => { so += s; return true; } }, stderr: { write: (s: string) => { se += s; return true; } },
    get out() { return so; }, get err() { return se; } };
}

describe('main', () => {
  it('main without a model gives 2 and the usage', async () => {
    const { o } = setup();
    const x = io();
    const code = await main(['triage', '--run', o.run, '--source', o.source, '--out', o.out],
      { call: async () => reply(goodAnswer), env: {}, stdout: x.stdout, stderr: x.stderr });
    expect(code).toBe(2);
    expect(x.err).toContain('triage: no model');
    expect(x.err).toContain('Usage');
  });
  it('main with --out in the session folder gives 2', async () => {
    const { o, session } = setup();
    const x = io();
    const code = await main(['triage', '--run', o.run, '--source', o.source, '--out', path.join(session, 'o'), '--model', 'm'],
      { call: async () => reply(goodAnswer), env: {}, stdout: x.stdout, stderr: x.stderr });
    expect(code).toBe(2);
    expect(x.err).toContain('--out must be outside');
  });
  it('a bad number gives 2', async () => {
    const { o } = setup();
    const x = io();
    const code = await main(['triage', '--run', o.run, '--source', o.source, '--out', o.out, '--model', 'm', '--max-turns', '0'],
      { call: async () => reply(goodAnswer), env: {}, stdout: x.stdout, stderr: x.stderr });
    expect(code).toBe(2);
  });
  it('main prints the paths and one line for each case', async () => {
    const { o } = setup();
    const x = io();
    const code = await main(['triage', '--run', o.run, '--source', o.source, '--out', o.out],
      { call: async () => reply(goodAnswer), env: { ANTHROPIC_MODEL: 'm' }, stdout: x.stdout, stderr: x.stderr });
    expect(code).toBe(0);
    expect(x.out).toContain('triage.md');
    expect(x.out).toContain('greet GOLDEN_OUTDATED (1/2 evidence verified)');
  });
});

const CASES_DIR = path.join(import.meta.dirname, '..', 'cases');
const caseIds = fs.existsSync(CASES_DIR)
  ? fs.readdirSync(CASES_DIR).filter((n) => fs.existsSync(path.join(CASES_DIR, n, 'expected.json'))).sort() : [];

describe.skipIf(caseIds.length === 0)('the cases of cases/', () => {
  it('each case of cases/ gives a case file and a report with the fake model', async () => {
    expect(caseIds.length).toBe(8);
    for (const id of caseIds) {
      const dir = path.join(CASES_DIR, id);
      const expected = JSON.parse(fs.readFileSync(path.join(dir, 'expected.json'), 'utf8'));
      const runs = fs.readdirSync(path.join(dir, 'session', 'runs')).sort();
      const runId = runs[runs.length - 1];
      const jobText = fs.readFileSync(path.join(dir, 'session', 'runs', runId, 'job-result.json'), 'utf8');
      const quote = jobText.split('\n').map((l) => l.trim()).find((l) => l.length >= 12)!;
      const job = JSON.parse(jobText) as { scenarios: { steps?: { id: string; status: string }[] }[] };
      const steps = (job.scenarios[0].steps ?? []).filter((s) => ['FAIL', 'ERROR', 'HANG'].includes(s.status))
        .map((s) => ({ id: s.id, status: s.status, reading: 'r' }));
      const answer = {
        class: expected.class, confidence: 'high', cause: 'c', action: { kind: 'investigate', detail: 'd' }, steps,
        evidence: [{ root: 'session', file: `runs/${runId}/job-result.json`, quote, says: 's' }],
        issueDraft: expected.class === 'REAL_BUG' ? 'Issue.' : null,
      };
      const out = path.join(tmp(), 'out');
      const sessionBefore = tree(path.join(dir, 'session'));
      const r = await triage({
        run: path.join(dir, 'session', 'runs', runId), source: path.join(dir, 'source'), since: null, out, mode: 'single',
        model: 'm', maxScenarios: 5, maxTurns: 30, ignoreUnfinished: true, timeoutMs: 1000,
        changes: { log: path.join(dir, 'input', 'changes.log'), diff: path.join(dir, 'input', 'changes.diff') },
      }, async () => reply(answer));
      expect(r.exitCode, `${id}: ${r.report.cases.map((c) => c.error).join(", ")}`).toBe(0);
      expect(r.report.cases.length, id).toBeGreaterThanOrEqual(1);
      expect(r.report.cases[0].class, id).toBe(expected.class);
      expect(r.report.cases[0].evidence?.[0].verified, id).toBe(true);
      expect(fs.existsSync(path.join(out, 'triage.md')), id).toBe(true);
      const caseFiles = fs.readdirSync(path.join(out, 'input'), { recursive: true }).map(String).filter((f) => f.endsWith('case.md'));
      expect(caseFiles.length, id).toBeGreaterThanOrEqual(1);
      expect(tree(path.join(dir, 'session')), id).toEqual(sessionBefore);
    }
  }, 60000);
});
