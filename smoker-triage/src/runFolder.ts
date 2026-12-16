import fs from 'node:fs';
import path from 'node:path';
import { JobResult, RunFolder, RunResult, Session, SuiteResult, TriageError } from './types.js';

function readJson(file: string): unknown | null {
  let text: string;
  try {
    text = fs.readFileSync(file, 'utf8');
  } catch {
    return null;
  }
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}

/**
 * The session of a run folder: the parent folder is `runs` and the folder above it has session.json.
 * The suite file is the field `suite` of session.json (default suite.json), relative to the session folder.
 */
function readSession(runDir: string): Session | null {
  const parent = path.dirname(runDir);
  if (path.basename(parent) !== 'runs') return null;
  const dir = path.dirname(parent);
  const sessionJson = readJson(path.join(dir, 'session.json'));
  if (sessionJson === null) return null;
  const named = sessionJson && typeof sessionJson === 'object' ? (sessionJson as { suite?: unknown }).suite : undefined;
  const suiteFile = path.resolve(dir, typeof named === 'string' && named !== '' ? named : 'suite.json');
  const suite = readJson(suiteFile) as { scenarios?: unknown } | null | undefined;
  const entries = suite && Array.isArray(suite.scenarios) ? suite.scenarios.filter((e): e is string => typeof e === 'string') : [];
  return { dir, suiteFile, scenarioEntries: entries };
}

/** The fields that triage reads of each scenario: a file of another tool or version is refused, not cast (F-57). */
function isJobResult(job: unknown): job is JobResult {
  if (job === null || typeof job !== 'object' || Array.isArray(job)) return false;
  const scenarios = (job as { scenarios?: unknown }).scenarios;
  return (
    Array.isArray(scenarios) &&
    scenarios.every((s: unknown) => {
      if (s === null || typeof s !== 'object') return false;
      // `name` is optional: a scenario file without it gives a job scenario without it.
      const e = s as { key?: unknown; status?: unknown };
      return typeof e.key === 'string' && typeof e.status === 'string';
    })
  );
}

/**
 * Reads a run folder. `checkFormat` false is for the older runs of the history: a run of an old tool can have no
 * scenario list, and its line shows dashes.
 */
export function readRunFolder(dir: string, checkFormat = true): RunFolder {
  const abs = path.resolve(dir);
  const job = readJson(path.join(abs, 'job-result.json'));
  if (job === null) throw new TriageError(`triage: ${dir} has no job-result.json`, 2);
  if (job === undefined || typeof job !== 'object') throw new TriageError(`triage: ${dir}: job-result.json is not JSON`, 2);
  if (checkFormat && !isJobResult(job)) {
    throw new TriageError(
      `triage: ${dir}: job-result.json has not the format of the tool (a list "scenarios" with "key" and "status")`,
      2,
    );
  }
  const suite = readJson(path.join(abs, 'suite-result.json'));
  return {
    dir: abs,
    id: path.basename(abs),
    job: job as JobResult,
    suite: suite && typeof suite === 'object' ? (suite as SuiteResult) : null,
    session: readSession(abs),
  };
}

export function readRunResult(run: RunFolder, dir: string): RunResult | null {
  const r = readJson(path.join(run.dir, dir, 'run-result.json'));
  return r && typeof r === 'object' ? (r as RunResult) : null;
}

function isFile(p: string): boolean {
  try {
    return fs.statSync(p).isFile();
  } catch {
    return false;
  }
}

function isDir(p: string): boolean {
  try {
    return fs.statSync(p).isDirectory();
  } catch {
    return false;
  }
}

/** The scenario file of a key: each entry of the suite is resolved against the folder of the suite file (as SuiteFile does). */
export function scenarioFile(run: RunFolder, key: string, fromResult?: string): string | null {
  if (run.session) {
    const base = path.dirname(run.session.suiteFile);
    for (const entry of run.session.scenarioEntries) {
      const p = path.resolve(base, entry);
      if (isDir(p)) {
        if (isFile(path.join(p, `${key}.json`))) return path.join(p, `${key}.json`);
      } else if (path.basename(p) === `${key}.json` && isFile(p)) {
        return p;
      }
    }
  }
  if (fromResult && isFile(fromResult)) return fromResult;
  return null;
}

export function goldenFile(file: string): string | null {
  const g = file.replace(/\.json$/, '.golden.json');
  return isFile(g) ? g : null;
}

export function appOutputs(run: RunFolder, dir: string | null): string[] {
  const numbered = fs.readdirSync(run.dir)
    .map((n) => ({ n, m: /^app-output-(\d+)\.log$/.exec(n) }))
    .filter((x) => x.m)
    .sort((a, b) => Number(a.m![1]) - Number(b.m![1]))
    .map((x) => path.join(run.dir, x.n));
  if (dir) {
    const own = path.join(run.dir, dir, 'app-output.log');
    if (isFile(own)) numbered.push(own);
  }
  return numbered;
}

export function listRuns(session: Session): string[] {
  const runs = path.join(session.dir, 'runs');
  if (!fs.existsSync(runs)) return [];
  return fs.readdirSync(runs)
    .filter((n) => isFile(path.join(runs, n, 'job-result.json')))
    .sort();
}
