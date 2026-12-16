import { JobScenario, RunFolder } from './types.js';

export interface ScenarioCase { kind: 'scenario'; id: string; scenario: JobScenario }
export interface RunCase { kind: 'run'; id: string; error: string; scenarios: JobScenario[] }
export type Case = ScenarioCase | RunCase;
/** scenarios: the scenario keys of a run case that was not triaged. */
export interface NotTriaged { scenario: string; reason: string; scenarios?: string[] }

export function caseId(key: string): string {
  if (key === '(application start)') return 'application-start';
  const id = key.replace(/[^A-Za-z0-9._-]/g, '_');
  return id === '' || id === '.' || id === '..' ? '_' : id;
}

export function selectCases(run: RunFolder, maxScenarios: number): { cases: Case[]; notTriaged: NotTriaged[] } {
  if (run.job.stopped) return { cases: [], notTriaged: [{ scenario: '(run)', reason: 'the run was stopped' }] };
  const all: Case[] = [];
  const runCases = new Map<string, RunCase>();
  for (const s of run.job.scenarios) {
    if (s.stopped) continue;
    if (s.status !== 'FAIL' && s.status !== 'ERROR' && s.status !== 'HANG') continue;
    const error = s.error ?? '';
    if (error.startsWith('not run:')) {
      let rc = runCases.get(error);
      if (!rc) {
        rc = { kind: 'run', id: runCases.size === 0 ? 'run' : `run-${runCases.size + 1}`, error, scenarios: [] };
        runCases.set(error, rc);
      }
      rc.scenarios.push(s);
    } else {
      all.push({ kind: 'scenario', id: caseId(s.key), scenario: s });
    }
  }
  all.push(...runCases.values());
  const cases = all.slice(0, maxScenarios);
  const notTriaged = all.slice(maxScenarios).map((c): NotTriaged => (c.kind === 'scenario'
    ? { scenario: c.scenario.key, reason: 'more than --max-scenarios' }
    : { scenario: c.id, reason: 'more than --max-scenarios', scenarios: c.scenarios.map((s) => s.key) }));
  return { cases, notTriaged };
}
