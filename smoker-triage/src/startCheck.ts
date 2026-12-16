import fs from 'node:fs';
import path from 'node:path';
import { RunFolder, TriageError } from './types.js';

/** Real path of the nearest folder that exists, plus the rest of the path. */
function realish(p: string): string {
  let cur = path.resolve(p);
  const rest: string[] = [];
  while (!fs.existsSync(cur)) {
    const parent = path.dirname(cur);
    if (parent === cur) break;
    rest.unshift(path.basename(cur));
    cur = parent;
  }
  return path.join(fs.realpathSync(cur), ...rest);
}

function inside(child: string, root: string): boolean {
  const rel = path.relative(root, child);
  return rel === '' || (rel !== '..' && !rel.startsWith('..' + path.sep) && !path.isAbsolute(rel));
}

export function startCheck(run: RunFolder, out: string, source: string, ignoreUnfinished: boolean): void {
  if (fs.existsSync(path.join(run.dir, 'job-progress.json'))) {
    throw new TriageError(`triage: the run ${run.id} is in progress (job-progress.json)`, 2);
  }
  const sessionDir = run.session ? run.session.dir : run.dir;
  if (run.session && !ignoreUnfinished) {
    const runsDir = path.join(run.session.dir, 'runs');
    const ids = fs.existsSync(runsDir) ? fs.readdirSync(runsDir).sort() : [];
    for (const id of ids) {
      if (id !== run.id && fs.existsSync(path.join(runsDir, id, 'job-progress.json'))) {
        throw new TriageError(
          `triage: the run ${id} of the session is in progress (job-progress.json). Use --ignore-unfinished for a run that was killed.`, 2);
      }
    }
  }
  if (run.session) {
    const rec = path.join(run.session.dir, 'record');
    if (fs.existsSync(path.join(rec, 'record.json')) && !fs.existsSync(path.join(rec, 'record-result.json'))) {
      throw new TriageError('triage: a recording of the session is in progress', 2);
    }
  }
  const realOut = realish(out);
  const roots = [sessionDir, source].map(realish);
  for (const root of roots) {
    if (inside(realOut, root)) {
      throw new TriageError('triage: --out must be outside the session folder and the source folder', 2);
    }
  }
  // The tool clears parts of <out>/input: a session or source folder below --out could be lost.
  for (const root of roots) {
    if (inside(root, realOut)) {
      throw new TriageError('triage: the session folder and the source folder must be outside --out', 2);
    }
  }
}
