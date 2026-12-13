import type { Answer } from './answer.js';
import type { NotTriaged } from './cases.js';
import type { Status } from './types.js';

export interface CaseReport extends Partial<Answer> {
  scenario: string; failedSteps?: number; status: Status | 'NOT_RUN'; turns: number; durationMs: number; costUsd: number | null; error: string | null;
}
export interface Report {
  version: 1; mode: 'agent' | 'single'; model: string;
  run: { folder: string; id: string; build: string | null };
  source: { folder: string; since: string | null; head: string | null };
  cases: CaseReport[]; notTriaged: NotTriaged[];
}

const one = (s: string): string => s.replace(/\s+/g, ' ').trim();

/** stepInfo: key `<scenario>/<step id>`, the status and the action (type and component) of each failed step. */
export function renderMarkdown(r: Report, stepInfo: Map<string, { status: Status; action: string }>): string {
  const out: string[] = [`# Triage of run ${r.run.id}`, ''];
  if (r.cases.length === 0) out.push('No failed scenario.', '');
  for (const c of r.cases) {
    if (c.status === 'NOT_RUN') {
      out.push(`## ${c.scenario} — ${c.error ?? 'not run'}`);
    } else {
      let n = c.failedSteps ?? 0;
      if (c.failedSteps === undefined) {
        for (const k of stepInfo.keys()) if (k.startsWith(`${c.scenario}/`)) n++;
        if (n === 0) n = c.steps?.length ?? 0;
      }
      out.push(n === 0 ? `## ${c.scenario} — ${c.status}` : `## ${c.scenario} — ${c.status} (${n} failed step${n === 1 ? '' : 's'})`);
    }
    if (c.error !== null && c.class === undefined) {
      if (c.status !== 'NOT_RUN') out.push(`Error: ${c.error}`);
      out.push('');
      continue;
    }
    if (c.class === undefined || c.action === undefined) { out.push(''); continue; }
    out.push(`Class:  ${c.class} (confidence ${c.confidence})`, `Cause:  ${one(c.cause ?? '')}`,
      `Action: ${c.action.kind} — ${one(c.action.detail)}`);
    if (c.steps && c.steps.length) {
      out.push('Steps:');
      for (const s of c.steps) {
        const info = stepInfo.get(`${c.scenario}/${s.id}`);
        out.push(`- ${s.id} ${s.status}${info ? ` (${info.action})` : ''}: ${one(s.reading)}`);
      }
    }
    if (c.evidence && c.evidence.length) {
      out.push('Evidence:');
      c.evidence.forEach((e, i) => {
        const where = e.root === 'session' ? e.file : `${e.root}/${e.file}`;
        out.push(`${i + 1}. ${where}${e.line !== null ? `:${e.line}` : ''}${e.verified ? '' : ' (not verified)'}`,
          `   > ${one(e.quote)}`, `   ${one(e.says)}`);
      });
    }
    if (c.issueDraft) out.push('Issue draft:', c.issueDraft.replace(/\s+$/, ''));
    out.push('');
  }
  if (r.notTriaged.length) {
    out.push('## Not triaged', '');
    for (const n of r.notTriaged) out.push(`- ${n.scenario}: ${n.reason}`);
    out.push('');
  }
  return out.join('\n');
}
