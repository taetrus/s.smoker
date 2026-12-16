import fs from 'node:fs';
import path from 'node:path';
import { checkAnswer } from './answer.js';
import { actionHead, buildCaseFile } from './caseFile.js';
import { allFailedStepIds, failedSteps } from './history.js';
import { selectCases } from './cases.js';
import { diffParts, termsOf, writeChanges } from './changes.js';
import { verifyEvidence } from './evidence.js';
import type { ModelCall } from './model.js';
import { agentPrompt, singlePrompt } from './prompt.js';
import { CaseReport, renderMarkdown, Report } from './report.js';
import { makeRoots } from './roots.js';
import { readRunFolder, readRunResult, scenarioFile } from './runFolder.js';
import { startCheck } from './startCheck.js';
import { TriageError, type Status } from './types.js';

export interface TriageOptions {
  run: string; source: string; since: string | null; out: string; mode: 'agent' | 'single';
  model: string; maxScenarios: number; maxTurns: number; ignoreUnfinished: boolean; timeoutMs: number;
  changes?: { log: string; diff: string };
  /** The cost limit of each model call in USD (maxBudgetUsd of the SDK). */
  maxCostUsd?: number;
}

/** The marker file of an input folder that the tool made. */
export const INPUT_MARKER = '.smoker-triage';

/**
 * Makes <out>/input, or clears the files that an earlier triage wrote there (a stale file could verify a quote).
 * It deletes only changes.log, changes.diff and the folders that hold a case.md, and only in a folder with the marker.
 * A folder without the marker is not the tool's folder: refused, nothing deleted.
 */
function prepareInput(input: string): void {
  if (!fs.existsSync(input)) {
    fs.mkdirSync(input, { recursive: true });
    fs.writeFileSync(path.join(input, INPUT_MARKER), 'This folder was made by smoker-triage. It deletes its own case folders here.\n');
    return;
  }
  if (!fs.lstatSync(input).isDirectory() || !fs.existsSync(path.join(input, INPUT_MARKER))) {
    throw new TriageError(`triage: ${input} exists and was not made by smoker-triage`, 2);
  }
  for (const d of fs.readdirSync(input, { withFileTypes: true })) {
    const p = path.join(input, d.name);
    if ((d.name === 'changes.log' || d.name === 'changes.diff') && !d.isDirectory()) fs.rmSync(p, { force: true });
    else if (d.isDirectory() && fs.existsSync(path.join(p, 'case.md'))) fs.rmSync(p, { recursive: true, force: true });
  }
}

export async function triage(o: TriageOptions, call: ModelCall): Promise<{ report: Report; exitCode: 0 | 1 }> {
  const run = readRunFolder(o.run);
  startCheck(run, o.out, o.source, o.ignoreUnfinished);
  const { cases, notTriaged } = selectCases(run, o.maxScenarios);

  const out = path.resolve(o.out);
  const input = path.join(out, 'input');
  prepareInput(input);
  let head: string | null = null;
  let changesLog: string | null = null;
  let changesDiff: string | null = null;
  if (o.since !== null) {
    const ch = writeChanges(o.source, o.since, input);
    head = ch.head;
    changesLog = fs.readFileSync(ch.log, 'utf8');
    changesDiff = fs.readFileSync(ch.diff, 'utf8');
  } else if (o.changes) {
    changesLog = fs.readFileSync(o.changes.log, 'utf8');
    changesDiff = fs.readFileSync(o.changes.diff, 'utf8');
    fs.writeFileSync(path.join(input, 'changes.log'), changesLog);
    fs.writeFileSync(path.join(input, 'changes.diff'), changesDiff);
  }
  const hasChanges = changesLog !== null;
  const roots = makeRoots(run.session ? run.session.dir : run.dir, o.source, input);
  const ctx = { source: path.resolve(o.source), out, hasChanges };

  const stepInfo = new Map<string, { status: Status; action: string }>();
  const reports: CaseReport[] = [];
  let valid = 0;
  for (const c of cases) {
    const name = c.kind === 'scenario' ? c.scenario.key : c.id;
    const status: Status | 'NOT_RUN' = c.kind === 'scenario' ? c.scenario.status : 'NOT_RUN';
    let stepIds: string[] = [];
    let otherFailed: string[] = [];
    let failedCount = 0;
    if (c.kind === 'scenario') {
      const rr = c.scenario.dir ? readRunResult(run, c.scenario.dir) : null;
      const file = scenarioFile(run, c.scenario.key, rr?.scenarioFile);
      const failed = failedSteps(rr);
      const all = allFailedStepIds(run, c);
      failedCount = all.length;
      stepIds = failed.map((s) => s.stepId);
      otherFailed = all.filter((id) => !stepIds.includes(id));
      for (const s of failed) stepInfo.set(`${name}/${s.stepId}`, { status: s.status, action: actionHead(file, s.stepId) });
    }
    const caseText = buildCaseFile(run, c, ctx);
    const caseDir = path.join(input, c.id);
    fs.mkdirSync(caseDir, { recursive: true });
    const caseFile = path.join(caseDir, 'case.md');
    fs.writeFileSync(caseFile, caseText);
    const prompt = o.mode === 'agent'
      ? agentPrompt(caseFile, roots)
      : singlePrompt(caseText, `${c.id}/case.md`, roots, changesLog, changesDiff !== null ? diffParts(changesDiff, termsOf(caseText)) : null);

    const rep: CaseReport = {
      scenario: name, ...(c.kind === 'scenario' ? { failedSteps: failedCount } : { runError: c.error, scenarios: c.scenarios.map((s) => s.key) }),
      status, turns: 0, durationMs: 0, costUsd: null, error: null,
    };
    try {
      const reply = await call({
        mode: o.mode, model: o.model, prompt, roots, cwd: input, maxTurns: o.maxTurns, timeoutMs: o.timeoutMs,
        ...(o.maxCostUsd !== undefined ? { maxBudgetUsd: o.maxCostUsd } : {}),
      });
      rep.turns = reply.turns; rep.durationMs = reply.durationMs; rep.costUsd = reply.costUsd;
      if (reply.error !== null) rep.error = reply.error;
      else if (reply.raw === null) rep.error = 'answer: no JSON answer';
      else {
        const checked = checkAnswer(reply.raw, c, stepIds, otherFailed);
        if ('error' in checked) rep.error = checked.error;
        else {
          const a = checked.answer;
          const evidence = a.evidence.map((e) => verifyEvidence(roots, e));
          if (evidence.some((e) => e.verified)) {
            Object.assign(rep, a, { evidence });
            valid++;
          } else {
            // Spec anti-goal 3: no class and no action without a verified quote.
            rep.error = 'answer: no verified evidence';
            rep.unverifiedClass = a.class;
            rep.evidence = evidence;
          }
        }
      }
    } catch (e) {
      rep.error = `model: ${e instanceof Error ? e.message : String(e)}`;
    }
    reports.push(rep);
  }

  const buildParts = (run.job.build ?? '').split(/[\\/]/).filter((x) => x !== '');
  const report: Report = {
    version: 1, mode: o.mode, model: o.model,
    run: { folder: run.dir, id: run.id, build: buildParts.length ? buildParts[buildParts.length - 1] : null },
    source: { folder: path.resolve(o.source), since: o.since, head },
    cases: reports, notTriaged,
  };
  fs.writeFileSync(path.join(out, 'triage.json'), JSON.stringify(report, null, 2) + '\n');
  fs.writeFileSync(path.join(out, 'triage.md'), renderMarkdown(report, stepInfo));
  return { report, exitCode: cases.length > 0 && valid === 0 ? 1 : 0 };
}
