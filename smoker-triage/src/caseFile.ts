import fs from 'node:fs';
import path from 'node:path';
import { Case } from './cases.js';
import { appOutputs, goldenFile, readRunResult, scenarioFile } from './runFolder.js';
import { historyLines, letter } from './history.js';
import { JobScenario, LogHit, RunFolder, RunResult, StepResult } from './types.js';

const MAX_STEPS = 5;
const MAX_DIFFS = 40;
const MAX_HIT_LINES = 50;
const MAX_DUMP_LINES = 60;

export interface CaseContext { source: string; out: string; hasChanges: boolean }

const dash = (v: unknown): string => (v === null || v === undefined || v === '' ? '-' : String(v));

function cut(lines: string[], max: number): string[] {
  return lines.length > max ? [...lines.slice(0, max), `(${lines.length - max} more not shown)`] : lines;
}

function lastPart(p: string | null | undefined): string {
  if (!p) return '-';
  const parts = p.split(/[\\/]/).filter((x) => x !== '');
  return parts.length ? parts[parts.length - 1] : '-';
}

function date(ms: number | undefined): string {
  return typeof ms === 'number' ? new Date(ms).toISOString() : '-';
}

interface FileStep { id?: string; action?: { type?: string; locator?: { name?: string; text?: string }; value?: unknown } }

function actionOf(file: string | null, stepId: string): string {
  if (!file) return '-';
  try {
    const steps = (JSON.parse(fs.readFileSync(file, 'utf8')) as { steps?: FileStep[] }).steps ?? [];
    const a = steps.find((s) => s.id === stepId)?.action;
    if (!a) return '-';
    const loc = a.locator?.name ?? a.locator?.text;
    const value = a.value === undefined || a.value === null ? '-' : typeof a.value === 'string' ? a.value : JSON.stringify(a.value);
    return `${dash(a.type)} ${dash(loc)} ${value === '' ? '-' : value}`;
  } catch {
    return '-';
  }
}

/** The type and the component of a step, for the report. */
export function actionHead(file: string | null, stepId: string): string {
  const parts = actionOf(file, stepId).split(' ');
  return parts.length >= 2 && parts[1] !== '-' ? `${parts[0]} ${parts[1]}` : parts[0];
}

/** The failed steps that the case file shows (FAIL, ERROR, HANG; at most 5). */
export function failedSteps(rr: RunResult | null): StepResult[] {
  if (!rr) return [];
  return rr.steps.filter((s) => s.status === 'FAIL' || s.status === 'ERROR' || s.status === 'HANG').slice(0, MAX_STEPS);
}

function fenced(lines: string[]): string[] {
  return ['```', ...lines, '```'];
}

function hitLines(h: LogHit): string[] {
  const out = [`- source: ${dash(h.source)}`, `  first line: ${dash(h.line)}`];
  if (h.text) out.push('  text:', ...fenced(cut(h.text.split('\n'), MAX_HIT_LINES)));
  else out.push('  text: -');
  return out;
}

function stepLines(s: StepResult, file: string | null): string[] {
  const out = [`### Step ${s.stepId}`, '',
    `- name: ${dash(s.stepName)}`, `- status: ${s.status}`, `- action: ${actionOf(file, s.stepId)}`, `- error: ${dash(s.error)}`];
  const diffs = s.differences ?? [];
  out.push(`- differences: ${diffs.length === 0 ? '-' : diffs.length}`);
  if (diffs.length) out.push(...fenced(cut(diffs, MAX_DIFFS)));
  const hits = s.logHits ?? [];
  out.push(`- log hits: ${hits.length === 0 ? '-' : hits.length}`);
  for (const h of hits) out.push(...hitLines(h));
  if (s.threadDump) out.push('- thread dump:', ...fenced(cut(s.threadDump.split('\n'), MAX_DUMP_LINES)));
  out.push('');
  return out;
}

function commandLogs(run: RunFolder): string[] {
  return fs.readdirSync(run.dir)
    .filter((n) => /^(before-\d+|reset-\d+-\d+|after-\d+)\.log$/.test(n))
    .sort()
    .map((n) => path.join(run.dir, n));
}

export function buildCaseFile(run: RunFolder, c: Case, ctx: CaseContext): string {
  const j = run.job;
  const L: string[] = [`# Case ${c.id}`, '', '## Run', '',
    `- id: ${run.id}`, `- started: ${date(j.startedAt)}`, `- origin: ${dash(j.origin)}`, `- application: ${dash(j.application)}`,
    `- locale: ${dash(j.locale)}`, `- timeZone: ${dash(j.timeZone)}`, `- java: ${dash(j.javaVersion)}`, `- os: ${dash(j.os)}`,
    `- build: ${lastPart(j.build)}`, '- scenarios:'];
  for (const s of j.scenarios) L.push(`  - ${s.key}: ${s.status}`);
  L.push('');

  let file: string | null = null;
  let golden: string | null = null;
  let runResultPath: string | null = null;
  let sc: JobScenario | null = null;
  if (c.kind === 'scenario') {
    sc = c.scenario;
    const rr = sc.dir ? readRunResult(run, sc.dir) : null;
    if (sc.dir) runResultPath = path.join(run.dir, sc.dir, 'run-result.json');
    file = scenarioFile(run, sc.key, rr?.scenarioFile);
    golden = file ? goldenFile(file) : null;
    const attempts = run.suite?.scenarios?.find((x) => x.name === sc!.key)?.attempts;
    const shared = path.join(run.dir, `${sc.key}.shared`);
    L.push('## Scenario', '', `- key: ${sc.key}`, `- status: ${sc.status}`, `- error: ${dash(sc.error)}`, `- note: ${dash(sc.note)}`,
      `- warnings: ${sc.warnings && sc.warnings.length ? sc.warnings.join('; ') : '-'}`, `- attempts: ${dash(attempts)}`,
      `- dir: ${dash(sc.dir)}`, `- shared folder: ${fs.existsSync(shared) ? shared : '-'}`, '');
    L.push('## Failed steps', '');
    if (!rr) L.push('-', '');
    else {
      const failed = rr.steps.filter((s) => s.status === 'FAIL' || s.status === 'ERROR' || s.status === 'HANG');
      if (failed.length === 0) L.push('-', '');
      for (const s of failedSteps(rr)) L.push(...stepLines(s, file));
      if (failed.length > MAX_STEPS) L.push(`(${failed.length - MAX_STEPS} more not shown)`, '');
    }
  } else {
    L.push('## Run failure', '', `- error: ${dash(c.error)}`, '- scenarios:');
    for (const s of c.scenarios) L.push(`  - ${s.key}: ${letter(s.status)} ${s.status}`);
    const errs = run.suite?.commandErrors ?? [];
    L.push(`- command errors: ${errs.length ? '' : '-'}`);
    for (const e of errs) L.push(`  - ${e}`);
    const logs = commandLogs(run);
    L.push(`- command logs: ${logs.length ? '' : '-'}`);
    for (const l of logs) L.push(`  - ${l}`);
    L.push('', '## Failed steps', '', '-', '');
  }

  L.push('## History', '');
  const h = historyLines(run, c);
  L.push(...(h.length ? fenced(h) : ['-']), '');

  L.push('## Paths', '', `- run folder: ${run.dir}`, `- run-result.json: ${dash(runResultPath)}`,
    `- scenario file: ${dash(file)}`, `- golden file: ${dash(golden)}`);
  const outs = appOutputs(run, sc ? sc.dir : null);
  L.push(`- application output: ${outs.length ? '' : '-'}`);
  for (const o of outs) L.push(`  - ${o}`);
  L.push(`- source: ${ctx.source}`);
  if (ctx.hasChanges) L.push(`- changes.log: ${path.join(ctx.out, 'input', 'changes.log')}`, `- changes.diff: ${path.join(ctx.out, 'input', 'changes.diff')}`);
  L.push('');
  return L.join('\n');
}
