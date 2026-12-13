import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { main } from '../src/cli.js';
import { ModelCall, ModelReply, ModelRequest } from '../src/model.js';
import { revealingWords } from '../src/scripts/case-edits.js';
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
  it('a session with a renamed suite file gives history, scenario file and golden file (C-1)', async () => {
    const session = path.join(tmp(), 'session');
    fs.cpSync(fx('session-renamed'), session, { recursive: true });
    const source = tmp();
    const out = path.join(tmp(), 'out');
    await triage({ ...setup().o, run: path.join(session, 'runs', '20261203-100000'), source, out }, async () => reply(goodAnswer));
    const md = fs.readFileSync(path.join(out, 'input', 'greet', 'case.md'), 'utf8');
    expect(md).toContain('20261201-100000 P s003=P s004=P');
    expect(md).toContain(`- scenario file: ${path.join(session, 'scenarios', 'greet.json')}`);
    expect(md).toContain(`- golden file: ${path.join(session, 'scenarios', 'greet.golden.json')}`);
  });
  it('an answer with no evidence gives no class and no action, exit 1 (C-2)', async () => {
    const { o, out } = setup();
    const r = await triage(o, async () => reply({ ...goodAnswer, evidence: [] }));
    expect(r.exitCode).toBe(1);
    const c = JSON.parse(fs.readFileSync(path.join(out, 'triage.json'), 'utf8')).cases[0];
    expect(c.error).toBe('answer: no verified evidence');
    expect(c.class).toBeUndefined();
    expect(c.action).toBeUndefined();
    expect(c.unverifiedClass).toBe('GOLDEN_OUTDATED');
    const md = fs.readFileSync(path.join(out, 'triage.md'), 'utf8');
    expect(md).toContain('Error: answer: no verified evidence');
    expect(md).not.toContain('Class:');
    expect(md).not.toContain('Action:');
  });
  it('an answer whose evidence is all not verified gives no class, and keeps the entries (C-2)', async () => {
    const { o, out } = setup();
    const r = await triage(o, async () => reply({ ...goodAnswer, evidence: [goodAnswer.evidence[1]] }));
    expect(r.exitCode).toBe(1);
    const c = JSON.parse(fs.readFileSync(path.join(out, 'triage.json'), 'utf8')).cases[0];
    expect(c.error).toBe('answer: no verified evidence');
    expect(c.class).toBeUndefined();
    expect(c.unverifiedClass).toBe('GOLDEN_OUTDATED');
    expect(c.evidence).toHaveLength(1);
    expect(c.evidence[0].verified).toBe(false);
    expect(fs.readFileSync(path.join(out, 'triage.md'), 'utf8')).not.toContain('approve');
  });
  it('a run case: heading with its id and run error, Scenarios line, Error line; a cut run case names its scenarios (I-2)', async () => {
    const run = path.join(tmp(), 'run');
    fs.cpSync(fx('run-notrun'), run, { recursive: true });
    const rj = path.join(run, 'job-result.json');
    const job = JSON.parse(fs.readFileSync(rj, 'utf8'));
    job.scenarios[2].error = 'not run: the before command failed';
    fs.writeFileSync(rj, JSON.stringify(job));
    const out = path.join(tmp(), 'out');
    const o: TriageOptions = { ...setup().o, run, source: tmp(), out };
    let n = 0;
    const r = await triage(o, async () => (n++ === 0 ? reply({ ...goodAnswer, class: 'ENVIRONMENT', steps: [], action: { kind: 'check-environment', detail: 'd' }, evidence: [] }) : reply(null)));
    const md = fs.readFileSync(path.join(out, 'triage.md'), 'utf8');
    expect(md).toContain('## run — not run: the application did not start\nScenarios: a, b\nError: answer: no verified evidence\n');
    expect(md).toContain('## run-2 — not run: the before command failed\nScenarios: c\nError: answer: no JSON answer\n');
    expect(r.report.cases.map((c) => [c.scenario, c.runError, c.scenarios])).toEqual([
      ['run', 'not run: the application did not start', ['a', 'b']], ['run-2', 'not run: the before command failed', ['c']]]);
    const cut = await triage({ ...o, out: path.join(tmp(), 'out'), maxScenarios: 1 }, async () => reply(null));
    expect(cut.report.notTriaged).toEqual([{ scenario: 'run-2', reason: 'more than --max-scenarios', scenarios: ['c'] }]);
  });
  it('a sixth real failed step in the answer is dropped and the answer stays valid (I-6)', async () => {
    const { o, out } = setup();
    const rr = path.join(o.run, 'greet', 'run-result.json');
    const res = JSON.parse(fs.readFileSync(rr, 'utf8'));
    const extra = Array.from({ length: 4 }, (_, i) => ({ stepId: `s10${i}`, stepName: 'x', status: 'FAIL' }));
    res.steps.push(...extra);
    fs.writeFileSync(rr, JSON.stringify(res));
    const ids = res.steps.filter((x: { status: string }) => x.status === 'FAIL').map((x: { stepId: string }) => x.stepId);
    expect(ids.length).toBe(6);
    const r = await triage(o, async () => reply({ ...goodAnswer, steps: ids.map((id: string) => ({ id, status: 'FAIL', reading: 'r' })) }));
    expect(r.report.cases[0].error).toBeNull();
    expect(r.report.cases[0].steps).toHaveLength(5);
    expect(r.report.cases[0].failedSteps).toBe(6);
    expect(fs.readFileSync(path.join(out, 'triage.md'), 'utf8')).toContain('(6 failed steps)');
  });
  it('a reused --out clears the old case folders and change files of the tool, and keeps a foreign file', async () => {
    const { o, out } = setup();
    await triage(o, async () => reply(goodAnswer));
    expect(fs.existsSync(path.join(out, 'input', '.smoker-triage'))).toBe(true);
    fs.mkdirSync(path.join(out, 'input', 'old'), { recursive: true });
    fs.writeFileSync(path.join(out, 'input', 'old', 'case.md'), 'a stale quote of the old run');
    fs.writeFileSync(path.join(out, 'input', 'changes.log'), 'an old log');
    fs.writeFileSync(path.join(out, 'input', 'notes.txt'), 'foreign');
    fs.mkdirSync(path.join(out, 'input', 'mine'));
    fs.writeFileSync(path.join(out, 'input', 'mine', 'keep.txt'), 'foreign');
    await triage(o, async () => reply(goodAnswer));
    expect(fs.existsSync(path.join(out, 'input', 'old'))).toBe(false);
    expect(fs.existsSync(path.join(out, 'input', 'changes.log'))).toBe(false);
    expect(fs.readFileSync(path.join(out, 'input', 'notes.txt'), 'utf8')).toBe('foreign');
    expect(fs.existsSync(path.join(out, 'input', 'mine', 'keep.txt'))).toBe(true);
    expect(fs.existsSync(path.join(out, 'input', 'greet', 'case.md'))).toBe(true);
  });
  it('an input folder without the marker is refused and stays as it is', async () => {
    const { o, out } = setup();
    fs.mkdirSync(path.join(out, 'input', 'greet'), { recursive: true });
    fs.writeFileSync(path.join(out, 'input', 'greet', 'case.md'), 'user data');
    const before = tree(path.join(out, 'input'));
    await expect(triage(o, async () => reply(goodAnswer))).rejects.toThrow(
      `triage: ${path.join(out, 'input')} exists and was not made by smoker-triage`);
    expect(tree(path.join(out, 'input'))).toEqual(before);
  });
  it('in single mode the evidence of the case file verifies with the root-relative path that the prompt names (I-1)', async () => {
    const { o } = setup();
    let prompt = '';
    const ev = [{ root: 'input', file: 'greet/case.md', quote: '## Failed steps', says: 's' },
      { root: 'input', file: 'input/greet/case.md', quote: '## Failed steps', says: 's' }];
    const r = await triage({ ...o, mode: 'single' }, async (req) => { prompt = req.prompt; return reply({ ...goodAnswer, evidence: ev }); });
    expect(prompt).toContain('root input, file greet/case.md');
    expect(r.report.cases[0].evidence!.map((e) => [e.file, e.verified])).toEqual([['greet/case.md', true], ['greet/case.md', true]]);
  });
  it('the cost limit goes to each model call (I-3)', async () => {
    const { o } = setup();
    const seen: (number | undefined)[] = [];
    await triage({ ...o, maxCostUsd: 0.25 }, async (req) => { seen.push(req.maxBudgetUsd); return reply(goodAnswer); });
    expect(seen).toEqual([0.25]);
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
  it('--max-cost gives maxBudgetUsd, the default is 1.00, and a wrong value gives 2 (I-3)', async () => {
    const seen: (number | undefined)[] = [];
    const call: ModelCall = async (req) => { seen.push(req.maxBudgetUsd); return reply(goodAnswer); };
    const a = setup();
    expect(await main(['triage', '--run', a.o.run, '--source', a.o.source, '--out', a.o.out, '--model', 'm', '--max-cost', '0.5'],
      { call, env: {}, ...io() })).toBe(0);
    const b = setup();
    expect(await main(['triage', '--run', b.o.run, '--source', b.o.source, '--out', b.o.out, '--model', 'm'], { call, env: {}, ...io() })).toBe(0);
    expect(seen).toEqual([0.5, 1]);
    for (const bad of ['0', '-1', 'abc', '1e3', '']) {
      const x = io();
      expect(await main(['triage', '--run', b.o.run, '--source', b.o.source, '--out', b.o.out, '--model', 'm', '--max-cost', bad],
        { call, env: {}, stdout: x.stdout, stderr: x.stderr }), bad).toBe(2);
    }
  });
  it('the endpoint line hides the user and password of the URL', async () => {
    const a = setup();
    const x = io();
    await main(['triage', '--run', a.o.run, '--source', a.o.source, '--out', a.o.out, '--model', 'm'],
      { call: async () => reply(goodAnswer), env: { ANTHROPIC_BASE_URL: 'https://user:pass@gw.example:8443/v1' }, stdout: x.stdout, stderr: x.stderr });
    expect(x.err).toBe('triage: model endpoint: https://gw.example:8443/v1\n');
  });
  it('main prints the model endpoint one time, before the first call (I-5)', async () => {
    const a = setup();
    const x = io();
    let errAtCall = '';
    await main(['triage', '--run', a.o.run, '--source', a.o.source, '--out', a.o.out, '--model', 'm'],
      { call: async () => { errAtCall = x.err; return reply(goodAnswer); }, env: { ANTHROPIC_BASE_URL: 'https://gw.example' }, stdout: x.stdout, stderr: x.stderr });
    expect(errAtCall).toBe('triage: model endpoint: https://gw.example\n');
    const b = setup();
    const y = io();
    await main(['triage', '--run', b.o.run, '--source', b.o.source, '--out', b.o.out, '--model', 'm'],
      { call: async () => reply(goodAnswer), env: {}, stdout: y.stdout, stderr: y.stderr });
    expect(y.err).toBe('triage: model endpoint: the public API (ANTHROPIC_BASE_URL is not set)\n');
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
  it('the case folders are c01 to c08 and expected.json names the case (C-3)', () => {
    expect(caseIds).toEqual(['c01', 'c02', 'c03', 'c04', 'c05', 'c06', 'c07', 'c08']);
    for (const id of caseIds) expect(typeof JSON.parse(fs.readFileSync(path.join(CASES_DIR, id, 'expected.json'), 'utf8')).name, id).toBe('string');
  });
  it('no file of a case below session, source or input holds a case name or a class name (C-3)', () => {
    const found: string[] = [];
    for (const id of caseIds) {
      for (const root of ['session', 'source', 'input']) {
        const dir = path.join(CASES_DIR, id, root);
        for (const f of fs.readdirSync(dir, { recursive: true }).map(String)) {
          const p = path.join(dir, f);
          if (!fs.statSync(p).isFile()) continue;
          const text = fs.readFileSync(p, 'utf8');
          for (const w of revealingWords()) if (text.includes(w) || f.includes(w)) found.push(`${id}/${root}/${f}: ${w}`);
        }
      }
    }
    expect(found).toEqual([]);
  });
  it('the prompts of each case hold no case name and no class name, in both modes (C-3)', async () => {
    const found: string[] = [];
    for (const id of caseIds) {
      const dir = path.join(CASES_DIR, id);
      const runs = fs.readdirSync(path.join(dir, 'session', 'runs')).sort();
      for (const mode of ['agent', 'single'] as const) {
        const out = path.join(tmp(), id, 'out');
        const prompts: string[] = [];
        await triage({
          run: path.join(dir, 'session', 'runs', runs[runs.length - 1]), source: path.join(dir, 'source'), since: null, out, mode,
          model: 'm', maxScenarios: 5, maxTurns: 30, ignoreUnfinished: true, timeoutMs: 1000,
          changes: { log: path.join(dir, 'input', 'changes.log'), diff: path.join(dir, 'input', 'changes.diff') },
        }, async (req) => { prompts.push(req.prompt); return reply(null); });
        expect(prompts.length, id).toBeGreaterThanOrEqual(1);
        for (const p of prompts) for (const w of revealingWords()) if (p.includes(w)) found.push(`${id} ${mode}: ${w}`);
        for (const f of fs.readdirSync(path.join(out, 'input'), { recursive: true }).map(String)) {
          const fp = path.join(out, 'input', f);
          if (!fs.statSync(fp).isFile()) continue;
          const text = fs.readFileSync(fp, 'utf8');
          for (const w of revealingWords()) if (text.includes(w)) found.push(`${id} ${mode} input/${f}: ${w}`);
        }
      }
    }
    expect(found).toEqual([]);
  }, 60000);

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
