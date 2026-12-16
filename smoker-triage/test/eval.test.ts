import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { main } from '../src/cli.js';
import { renderTable, runEval } from '../src/eval.js';
import type { ModelCall, ModelReply } from '../src/model.js';

const fx = (n: string) => path.join(import.meta.dirname, 'fixtures', n);
const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), 'ev-'));
const QUOTE = 'CHANGED [#demo.frame]/#demo.result .text: expected="Merhaba Kerem" actual="Hello Kerem"';

function answer(klass: string, verified = true) {
  return {
    class: klass, confidence: 'high', cause: 'c',
    action: { kind: 'investigate', detail: 'd' },
    steps: [{ id: 's003', status: 'FAIL', reading: 'r' }, { id: 's004', status: 'FAIL', reading: 'r' }],
    evidence: [{ root: 'session', file: 'runs/20261203-100000/greet/run-result.json',
      quote: verified ? QUOTE : 'there is no such text in the file', says: 's' }],
    issueDraft: klass === 'REAL_BUG' ? 'draft' : null,
  };
}
const reply = (raw: unknown): ModelReply => ({ raw, text: '', turns: 4, durationMs: 1250, costUsd: 0.5, error: null });
/** A fake that answers with the next entry of the list at each call. */
function fake(list: unknown[]): ModelCall {
  let n = 0;
  return async () => reply(list[n++ % list.length]);
}

function setup(expected: object = { class: 'GOLDEN_OUTDATED', keyFiles: ['run-result.json'] }, ids = ['sample']) {
  const casesDir = tmp();
  for (const id of ids) {
    fs.cpSync(fx('cases/sample'), path.join(casesDir, id), { recursive: true });
    fs.writeFileSync(path.join(casesDir, id, 'expected.json'), JSON.stringify(expected));
  }
  const outDir = tmp();
  return { casesDir, outDir };
}
const opts = (s: { casesDir: string; outDir: string }, repeat = 3) => ({ ...s, mode: 'agent' as const, model: 'm', repeat });

describe('eval', () => {
  it('two right repeats of three make a case right', async () => {
    const s = setup();
    const r = await runEval(opts(s), fake([answer('GOLDEN_OUTDATED'), answer('FLAKY'), answer('GOLDEN_OUTDATED')]));
    expect(r.cases[0].repeats.map((x) => x.right)).toEqual([true, false, true]);
    expect(r.cases[0].right).toBe(true);
    expect(r.rightCases).toBe(1);
  });
  it('one right repeat of three does not', async () => {
    const s = setup();
    const r = await runEval(opts(s), fake([answer('GOLDEN_OUTDATED'), answer('FLAKY'), answer('UNCLEAR')]));
    expect(r.cases[0].right).toBe(false);
    expect(r.rightCases).toBe(0);
  });
  it('one right repeat of one is enough', async () => {
    const s = setup();
    const r = await runEval(opts(s, 1), fake([answer('GOLDEN_OUTDATED')]));
    expect(r.cases[0].right).toBe(true);
  });
  it('a right class without a verified entry is not right', async () => {
    const s = setup();
    const r = await runEval(opts(s, 1), fake([answer('GOLDEN_OUTDATED', false)]));
    const rep = r.cases[0].repeats[0];
    expect(rep.class).toBeNull();
    expect(rep.unverifiedClass).toBe('GOLDEN_OUTDATED');
    expect(rep.error).toBe('answer: no verified evidence');
    expect(rep.verified).toBe(0);
    expect(rep.entries).toBe(1);
    expect(rep.right).toBe(false);
    expect(r.cases[0].right).toBe(false);
    expect(r.verifiedShare).toBe(0);
  });
  it('REAL_BUG answered as GOLDEN_OUTDATED is counted', async () => {
    const s = setup({ class: 'REAL_BUG', keyFiles: ['run-result.json'] });
    const r = await runEval(opts(s), fake([answer('GOLDEN_OUTDATED'), answer('UNCLEAR'), answer('GOLDEN_OUTDATED')]));
    expect(r.realBugAsGoldenOutdated).toBe(2);
  });
  it('the key file column does not change right', async () => {
    const a = await runEval(opts(setup({ class: 'GOLDEN_OUTDATED', keyFiles: ['run-result.json'] }), 1), fake([answer('GOLDEN_OUTDATED')]));
    const b = await runEval(opts(setup({ class: 'GOLDEN_OUTDATED', keyFiles: ['Nothing.java'] }), 1), fake([answer('GOLDEN_OUTDATED')]));
    expect(a.cases[0].repeats[0].keyFileNamed).toBe(true);
    expect(b.cases[0].repeats[0].keyFileNamed).toBe(false);
    expect(a.cases[0].right).toBe(true);
    expect(b.cases[0].right).toBe(true);
  });
  it('an error repeat has class null and is not right', async () => {
    const s = setup();
    const r = await runEval(opts(s, 1), fake([{ nope: 1 }]));
    const rep = r.cases[0].repeats[0];
    expect(rep.class).toBeNull();
    expect(rep.right).toBe(false);
    expect(rep.error).toContain('answer');
  });
  it('the files are written and the table has one row for each case and the totals line', async () => {
    const s = setup(undefined, ['b-case', 'a-case']);
    const r = await runEval(opts(s, 1), fake([answer('GOLDEN_OUTDATED')]));
    const table = renderTable(r);
    const rows = table.split('\n').filter((l) => /^\| (a|b)-case /.test(l));
    expect(rows).toHaveLength(2);
    expect(rows[0]).toContain('a-case');
    expect(rows[0]).toContain('1.3');
    expect(rows[0]).toContain('0.50');
    expect(table).toMatch(/Right cases: 2 of 2/);
    expect(fs.readFileSync(path.join(s.outDir, 'eval-table-agent.md'), 'utf8')).toBe(table);
    expect(JSON.parse(fs.readFileSync(path.join(s.outDir, 'eval-result-agent.json'), 'utf8')).rightCases).toBe(2);
    expect(fs.existsSync(path.join(s.outDir, 'agent', 'a-case', '1', 'triage.json'))).toBe(true);
  });
  it('--case runs one case', async () => {
    const s = setup(undefined, ['a-case', 'b-case']);
    const r = await runEval({ ...opts(s, 1), only: 'b-case' }, fake([answer('GOLDEN_OUTDATED')]));
    expect(r.cases.map((c) => c.id)).toEqual(['b-case']);
    await expect(runEval({ ...opts(s, 1), only: 'nope' }, fake([answer('FLAKY')]))).rejects.toThrow(/no case nope/);
  });
});

describe('eval progress and partial results', () => {
  it('prints one progress line for each repeat', async () => {
    const s = setup(undefined, ['c01']);
    const lines: string[] = [];
    await runEval({ ...opts(s, 2), progress: (l) => lines.push(l) }, fake([answer('GOLDEN_OUTDATED'), { nope: 1 }]));
    expect(lines).toEqual(['eval: c01 1/2 GOLDEN_OUTDATED', 'eval: c01 2/2 ERROR']);
  });
  it('the result files hold each finished case before the next case starts', async () => {
    const s = setup(undefined, ['c01', 'c02']);
    let seenAtSecond: unknown = null;
    let n = 0;
    await runEval(opts(s, 1), async () => {
      if (n++ === 1) seenAtSecond = JSON.parse(fs.readFileSync(path.join(s.outDir, 'eval-result-agent.json'), 'utf8'));
      return reply(answer('GOLDEN_OUTDATED'));
    });
    expect((seenAtSecond as { cases: { id: string }[] }).cases.map((c) => c.id)).toEqual(['c01']);
    expect(fs.readFileSync(path.join(s.outDir, 'eval-table-agent.md'), 'utf8')).toContain('| c02 ');
  });
  it('a refused triage of one case is an error repeat, and the next case runs', async () => {
    const s = setup(undefined, ['c01', 'c02']);
    fs.rmSync(path.join(s.casesDir, 'c01', 'session', 'runs'), { recursive: true });
    const r = await runEval(opts(s, 1), fake([answer('GOLDEN_OUTDATED')]));
    expect(r.cases[0].repeats[0]).toMatchObject({ class: null, right: false });
    expect(r.cases[0].repeats[0].error).toContain('no run folder');
    expect(r.cases[1].right).toBe(true);
  });
  it('the table shows the name of expected.json beside the neutral id', async () => {
    const s = setup({ class: 'GOLDEN_OUTDATED', keyFiles: ['run-result.json'], name: 'golden-label' }, ['c01']);
    const r = await runEval(opts(s, 1), fake([answer('GOLDEN_OUTDATED')]));
    expect(r.cases[0].name).toBe('golden-label');
    expect(renderTable(r)).toMatch(/^\| c01 \| golden-label \| GOLDEN_OUTDATED \|/m);
  });
  it('the cost limit goes to each call', async () => {
    const s = setup(undefined, ['c01']);
    const seen: (number | undefined)[] = [];
    await runEval({ ...opts(s, 2), maxCostUsd: 0.3 }, async (req) => { seen.push(req.maxBudgetUsd); return reply(answer('GOLDEN_OUTDATED')); });
    expect(seen).toEqual([0.3, 0.3]);
  });
});

describe('eval command', () => {
  const io = () => {
    let out = ''; let err = '';
    return { stdout: { write: (s: string) => { out += s; } }, stderr: { write: (s: string) => { err += s; } },
      get out() { return out; }, get err() { return err; } };
  };
  it('eval without a model gives exit code 2', async () => {
    const s = setup(); const d = io();
    const code = await main(['eval', '--cases', s.casesDir, '--out', s.outDir], { call: fake([answer('FLAKY')]), env: {}, ...d });
    expect(code).toBe(2);
    expect(d.err).toContain('no model');
  });
  it('eval runs, prints the table and gives exit code 0', async () => {
    const s = setup(); const d = io();
    const code = await main(['eval', '--cases', s.casesDir, '--out', s.outDir, '--model', 'm', '--repeat', '1', '--mode', 'single'],
      { call: fake([answer('GOLDEN_OUTDATED')]), env: {}, ...d });
    expect(code).toBe(0);
    expect(d.out).toContain('Right cases: 1 of 1');
    expect(fs.existsSync(path.join(s.outDir, 'eval-table-single.md'))).toBe(true);
  });
  it('eval prints the endpoint line and the progress lines', async () => {
    const s = setup(); const d = io();
    await main(['eval', '--cases', s.casesDir, '--out', s.outDir, '--model', 'm', '--repeat', '1', '--max-cost', '2'],
      { call: fake([answer('GOLDEN_OUTDATED')]), env: {}, ...d });
    expect(d.err).toContain('triage: model endpoint: the public API (ANTHROPIC_BASE_URL is not set)');
    expect(d.err).toContain('eval: sample 1/1 GOLDEN_OUTDATED');
  });
});
