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

function readSession(runDir: string): Session | null {
  const parent = path.dirname(runDir);
  if (path.basename(parent) !== 'runs') return null;
  const dir = path.dirname(parent);
  const suiteFile = path.join(dir, 'suite.json');
  if (!fs.existsSync(path.join(dir, 'session.json')) || !fs.existsSync(suiteFile)) return null;
  const suite = readJson(suiteFile) as { scenarios?: unknown } | null | undefined;
  const entries = suite && Array.isArray(suite.scenarios) ? suite.scenarios.filter((e): e is string => typeof e === 'string') : [];
  return { dir, suiteFile, scenarioEntries: entries };
}

export function readRunFolder(dir: string): RunFolder {
  const abs = path.resolve(dir);
  const job = readJson(path.join(abs, 'job-result.json'));
  if (job === null) throw new TriageError(`triage: ${dir} has no job-result.json`, 2);
  if (job === undefined || typeof job !== 'object') throw new TriageError(`triage: ${dir}: job-result.json is not JSON`, 2);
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

export function scenarioFile(run: RunFolder, key: string, fromResult?: string): string | null {
  if (run.session) {
    for (const entry of run.session.scenarioEntries) {
      const p = path.resolve(run.session.dir, entry);
      if (entry.endsWith('.json')) {
        if (path.basename(p) === `${key}.json` && isFile(p)) return p;
      } else if (isFile(path.join(p, `${key}.json`))) {
        return path.join(p, `${key}.json`);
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
