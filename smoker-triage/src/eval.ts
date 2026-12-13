import fs from 'node:fs';
import path from 'node:path';
import type { Klass } from './answer.js';
import type { ModelCall } from './model.js';
import { triage } from './triage.js';
import { TriageError } from './types.js';

export interface Expected { class: Klass; keyFiles: string[] }
export interface RepeatResult {
  class: Klass | null; right: boolean; keyFileNamed: boolean; verified: number; entries: number;
  turns: number; seconds: number; costUsd: number | null; error: string | null;
}
export interface CaseScore { id: string; expected: Klass; repeats: RepeatResult[]; right: boolean }
export interface EvalResult {
  mode: 'agent' | 'single'; model: string; repeat: number; cases: CaseScore[]; rightCases: number;
  realBugAsGoldenOutdated: number; verifiedShare: number;
}
export interface EvalOptions {
  casesDir: string; outDir: string; mode: 'agent' | 'single'; model: string; repeat: number; only?: string;
}

const round1 = (n: number) => Math.round(n * 10) / 10;

function readExpected(dir: string, id: string): Expected {
  const f = path.join(dir, 'expected.json');
  if (!fs.existsSync(f)) throw new TriageError(`eval: the case ${id} has no expected.json`, 2);
  const e = JSON.parse(fs.readFileSync(f, 'utf8'));
  if (typeof e.class !== 'string' || !Array.isArray(e.keyFiles)) throw new TriageError(`eval: expected.json of ${id} is wrong`, 2);
  return e as Expected;
}

function newestRun(caseDir: string, id: string): string {
  const runs = path.join(caseDir, 'session', 'runs');
  const names = fs.existsSync(runs)
    ? fs.readdirSync(runs).filter((n) => fs.statSync(path.join(runs, n)).isDirectory()).sort() : [];
  if (names.length === 0) throw new TriageError(`eval: the case ${id} has no run folder`, 2);
  return path.join(runs, names[names.length - 1]);
}

export async function runEval(o: EvalOptions, call: ModelCall): Promise<EvalResult> {
  const ids = fs.readdirSync(o.casesDir).filter((n) => fs.existsSync(path.join(o.casesDir, n, 'expected.json'))).sort();
  const chosen = o.only === undefined ? ids : ids.filter((n) => n === o.only);
  if (chosen.length === 0) throw new TriageError(o.only === undefined ? `eval: no case in ${o.casesDir}` : `eval: no case ${o.only} in ${o.casesDir}`, 2);
  const need = Math.ceil((2 * o.repeat) / 3);
  const cases: CaseScore[] = [];
  for (const id of chosen) {
    const dir = path.join(o.casesDir, id);
    const exp = readExpected(dir, id);
    const run = newestRun(dir, id);
    const repeats: RepeatResult[] = [];
    for (let k = 1; k <= o.repeat; k++) {
      const { report } = await triage({
        run, source: path.join(dir, 'source'), since: null, out: path.join(o.outDir, o.mode, id, String(k)),
        mode: o.mode, model: o.model, maxScenarios: 5, maxTurns: 30, ignoreUnfinished: true, timeoutMs: 600000,
        changes: { log: path.join(dir, 'input', 'changes.log'), diff: path.join(dir, 'input', 'changes.diff') },
      }, call);
      const c = report.cases.find((x) => x.class) ?? report.cases[0];
      const ev = c?.evidence ?? [];
      const klass = (c?.class ?? null) as Klass | null;
      const verified = ev.filter((e) => e.verified).length;
      repeats.push({
        class: klass,
        right: klass === exp.class && verified >= 1,
        keyFileNamed: ev.some((e) => exp.keyFiles.some((kf) => e.file.includes(kf))),
        verified, entries: ev.length,
        turns: c?.turns ?? 0, seconds: round1((c?.durationMs ?? 0) / 1000), costUsd: c?.costUsd ?? null,
        error: c ? (c.error ?? null) : 'no case in the report',
      });
    }
    cases.push({ id, expected: exp.class, repeats, right: repeats.filter((r) => r.right).length >= need });
  }
  const all = cases.flatMap((c) => c.repeats);
  const entries = all.reduce((n, r) => n + r.entries, 0);
  const result: EvalResult = {
    mode: o.mode, model: o.model, repeat: o.repeat, cases,
    rightCases: cases.filter((c) => c.right).length,
    realBugAsGoldenOutdated: cases.filter((c) => c.expected === 'REAL_BUG')
      .reduce((n, c) => n + c.repeats.filter((r) => r.class === 'GOLDEN_OUTDATED').length, 0),
    verifiedShare: entries === 0 ? 0 : all.reduce((n, r) => n + r.verified, 0) / entries,
  };
  fs.mkdirSync(o.outDir, { recursive: true });
  fs.writeFileSync(path.join(o.outDir, `eval-result-${o.mode}.json`), JSON.stringify(result, null, 2) + '\n');
  fs.writeFileSync(path.join(o.outDir, `eval-table-${o.mode}.md`), renderTable(result));
  return result;
}

export function renderTable(r: EvalResult): string {
  const lines = [
    `# Evaluation: mode ${r.mode}, model ${r.model}, ${r.repeat} repeat(s)`, '',
    '| case | expected | classes of the repeats | right | key file named | verified | turns | seconds | cost (USD) |',
    '|---|---|---|---|---|---|---|---|---|',
  ];
  for (const c of r.cases) {
    const reps = c.repeats;
    const costs = reps.map((x) => x.costUsd);
    const cost = costs.every((x) => x === null) ? '-' : costs.reduce<number>((n, x) => n + (x ?? 0), 0).toFixed(2);
    lines.push(`| ${c.id} | ${c.expected} | ${reps.map((x) => x.class ?? 'ERROR').join(', ')} | ${c.right ? 'yes' : 'no'} | `
      + `${reps.filter((x) => x.keyFileNamed).length}/${reps.length} | `
      + `${reps.reduce((n, x) => n + x.verified, 0)}/${reps.reduce((n, x) => n + x.entries, 0)} | `
      + `${reps.reduce((n, x) => n + x.turns, 0)} | ${round1(reps.reduce((n, x) => n + x.seconds, 0)).toFixed(1)} | ${cost} |`);
  }
  lines.push('', `Right cases: ${r.rightCases} of ${r.cases.length}. `
    + `REAL_BUG answered as GOLDEN_OUTDATED: ${r.realBugAsGoldenOutdated} repeat(s). `
    + `Verified evidence: ${(r.verifiedShare * 100).toFixed(1)} %.`, '');
  return lines.join('\n');
}
