import path from 'node:path';
import { Case } from './cases.js';
import { listRuns, readRunFolder, readRunResult } from './runFolder.js';
import { JobScenario, RunFolder, RunResult, Status, StepResult } from './types.js';

const LETTERS: Record<Status, string> = { PASS: 'P', FAIL: 'F', HANG: 'H', ERROR: 'E', NO_GOLDEN: 'N', SKIPPED: 'S' };
const FAILED = new Set<Status>(['FAIL', 'ERROR', 'HANG']);
const MAX_RUNS = 20;
const MAX_DIFFS = 5;

export const letter = (s: Status | undefined | null): string => (s ? LETTERS[s] ?? '-' : '-');

function scenariosOf(run: RunFolder, c: Case): JobScenario[] {
  const keys = c.kind === 'scenario' ? [c.scenario.key] : c.scenarios.map((s) => s.key);
  return keys.map((k) => run.job.scenarios.find((s) => s.key === k)).filter((s): s is JobScenario => !!s);
}

const MAX_STEPS = 5;

/** The failed steps that the case file shows (FAIL, ERROR, HANG; at most 5). */
export function failedSteps(rr: RunResult | null): StepResult[] {
  if (!rr) return [];
  return rr.steps.filter((s) => FAILED.has(s.status)).slice(0, MAX_STEPS);
}

/**
 * The ids of the failed steps that the case file shows, for a scenario case. The case file, the history,
 * the prompt check and the report use this one list.
 */
export function failedStepIds(run: RunFolder, c: Case): string[] {
  if (c.kind !== 'scenario') return [];
  return failedSteps(c.scenario.dir ? readRunResult(run, c.scenario.dir) : null).map((s) => s.stepId);
}

/** The ids of all failed steps of a scenario case (no limit), from run-result.json or else from job-result.json. */
export function allFailedStepIds(run: RunFolder, c: Case): string[] {
  if (c.kind !== 'scenario') return [];
  const rr = c.scenario.dir ? readRunResult(run, c.scenario.dir) : null;
  const steps = rr ? rr.steps.map((s) => ({ id: s.stepId, status: s.status }))
    : (c.scenario.steps ?? []).map((s) => ({ id: s.id, status: s.status }));
  return steps.filter((s) => FAILED.has(s.status)).map((s) => s.id);
}

function buildPart(build: string | null | undefined): string {
  if (!build) return '-';
  const parts = build.split(/[\\/]/).filter((p) => p !== '');
  return parts.length ? parts[parts.length - 1] : '-';
}

export function historyLines(run: RunFolder, c: Case): string[] {
  if (!run.session) return [];
  const ids = listRuns(run.session).filter((id) => id <= run.id).slice(-MAX_RUNS);
  const stepIds = failedStepIds(run, c);
  const lines: string[] = [];
  for (const id of ids) {
    let f: RunFolder;
    try {
      f = id === run.id ? run : readRunFolder(path.join(run.session.dir, 'runs', id), false);
    } catch {
      lines.push(`${id} (damaged job-result.json)`);
      continue;
    }
    const scenarios = Array.isArray(f.job.scenarios) ? f.job.scenarios : [];
    const j = f.job;
    const parts: string[] = [id];
    const diffs: string[] = [];
    if (c.kind === 'scenario') {
      const s = scenarios.find((x) => x.key === c.scenario.key);
      parts.push(letter(s?.status));
      const rr: RunResult | null = s?.dir ? readRunResult(f, s.dir) : null;
      for (const sid of stepIds) {
        const st = rr ? rr.steps.find((x) => x.stepId === sid) : undefined;
        const status = st?.status ?? s?.steps?.find((x) => x.id === sid)?.status;
        parts.push(`${sid}=${letter(status)}`);
        if (st && FAILED.has(st.status)) diffs.push(...(st.differences ?? []));
      }
    } else {
      for (const s of c.scenarios) parts.push(`${s.key}=${letter(scenarios.find((x) => x.key === s.key)?.status)}`);
    }
    parts.push(`build=${buildPart(j.build)}`, `locale=${j.locale ?? '-'}`, `timeZone=${j.timeZone ?? '-'}`, `java=${j.javaVersion ?? '-'}`);
    if (id === run.id) parts.push('(this run)');
    lines.push(parts.join(' '));
    for (const d of diffs.slice(0, MAX_DIFFS)) lines.push(`    ${d}`);
  }
  return lines;
}
