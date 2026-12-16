export class TriageError extends Error {
  exitCode: 1 | 2;
  constructor(message: string, exitCode: 1 | 2 = 2) {
    super(message);
    this.name = 'TriageError';
    this.exitCode = exitCode;
  }
}

export type Status = 'PASS' | 'FAIL' | 'HANG' | 'ERROR' | 'NO_GOLDEN' | 'SKIPPED';

export interface JobStep { id: string; name: string; group?: string; status: Status }

export interface JobScenario {
  key: string; dir: string | null; name?: string; status: Status; note?: string | null;
  error?: string | null; skippedSteps?: number | null; skipReason?: string | null; stopped?: boolean | null;
  warnings?: string[]; steps?: JobStep[];
}

export interface JobResult {
  version: number; label?: string; startedAt: number; finishedAt: number; javaVersion?: string;
  os?: string; locale?: string; timeZone?: string; lookAndFeel?: string; stopped?: boolean | null; origin?: string;
  build?: string | null; application?: string; only?: string[]; skipped?: number; scenarios: JobScenario[];
}

export interface SuiteResult {
  applicationStarts?: number;
  scenarios?: { name: string; status: Status; attempts: number }[];
  commandErrors?: string[];
}

export interface LogHit { timestamp: number; source: string; line: string; text?: string | null }

export interface StepResult {
  stepId: string; stepName: string; group?: string; status: Status; durationMs?: number;
  differences?: string[]; logHits?: LogHit[]; threadDump?: string | null; error?: string | null;
}

export interface RunResult {
  scenarioName: string; scenarioFile?: string; status: Status; error?: string | null;
  note?: string | null; steps: StepResult[];
}

/** scenarioEntries: the entries of "scenarios" in suite.json. */
export interface Session { dir: string; suiteFile: string; scenarioEntries: string[] }

export interface RunFolder { dir: string; id: string; job: JobResult; suite: SuiteResult | null; session: Session | null }
