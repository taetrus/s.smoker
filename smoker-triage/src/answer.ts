import type { Case } from './cases.js';
import type { RootName } from './roots.js';
import type { Status } from './types.js';

export type Klass = 'REAL_BUG' | 'FLAKY' | 'GOLDEN_OUTDATED' | 'ENVIRONMENT' | 'UNCLEAR';
export type ActionKind = 'fix' | 'rerun' | 'approve' | 'ignore-field' | 'check-environment' | 'investigate';
export interface Evidence { root: RootName; file: string; line: number | null; quote: string; says: string; verified?: boolean }
export interface Answer {
  class: Klass; confidence: 'high' | 'medium' | 'low'; cause: string;
  action: { kind: ActionKind; detail: string }; steps: { id: string; status: Status; reading: string }[];
  evidence: Evidence[]; issueDraft: string | null;
}

const CLASSES: Klass[] = ['REAL_BUG', 'FLAKY', 'GOLDEN_OUTDATED', 'ENVIRONMENT', 'UNCLEAR'];
const CONFIDENCES = ['high', 'medium', 'low'];
const KINDS: ActionKind[] = ['fix', 'rerun', 'approve', 'ignore-field', 'check-environment', 'investigate'];
const ROOTS: RootName[] = ['session', 'source', 'input'];
const STATUSES: Status[] = ['PASS', 'FAIL', 'HANG', 'ERROR', 'NO_GOLDEN', 'SKIPPED'];

export const ANSWER_SCHEMA: object = {
  type: 'object',
  additionalProperties: false,
  required: ['class', 'confidence', 'cause', 'action', 'steps', 'evidence', 'issueDraft'],
  properties: {
    class: { type: 'string', enum: CLASSES },
    confidence: { type: 'string', enum: CONFIDENCES },
    cause: { type: 'string' },
    action: {
      type: 'object', additionalProperties: false, required: ['kind', 'detail'],
      properties: { kind: { type: 'string', enum: KINDS }, detail: { type: 'string' } },
    },
    steps: {
      type: 'array',
      items: {
        type: 'object', additionalProperties: false, required: ['id', 'status', 'reading'],
        properties: { id: { type: 'string' }, status: { type: 'string', enum: STATUSES }, reading: { type: 'string' } },
      },
    },
    evidence: {
      type: 'array',
      items: {
        type: 'object', additionalProperties: false, required: ['root', 'file', 'quote', 'says'],
        properties: {
          root: { type: 'string', enum: ROOTS }, file: { type: 'string' },
          quote: { type: 'string' }, says: { type: 'string' },
        },
      },
    },
    issueDraft: { type: ['string', 'null'] },
  },
};

function tryParseObject(s: string): unknown | null {
  try {
    const v = JSON.parse(s);
    return v !== null && typeof v === 'object' && !Array.isArray(v) ? v : null;
  } catch { return null; }
}

/** End index (inclusive) of the balanced object that starts at i, or -1. */
function balancedEnd(text: string, i: number): number {
  let depth = 0;
  let inStr = false;
  for (let j = i; j < text.length; j++) {
    const ch = text[j];
    if (inStr) {
      if (ch === '\\') j++;
      else if (ch === '"') inStr = false;
    } else if (ch === '"') inStr = true;
    else if (ch === '{') depth++;
    else if (ch === '}' && --depth === 0) return j;
  }
  return -1;
}

export function lastJsonObject(text: string): unknown | null {
  const fence = /```json[^\S\r\n]*\r?\n([\s\S]*?)```/gi;
  let fenced: unknown | null = null;
  for (let m = fence.exec(text); m !== null; m = fence.exec(text)) {
    const v = tryParseObject(m[1].trim());
    if (v !== null) fenced = v;
  }
  if (fenced !== null) return fenced;
  let found: unknown | null = null;
  for (let i = 0; i < text.length; i++) {
    if (text[i] !== '{') continue;
    const end = balancedEnd(text, i);
    if (end < 0) continue;
    const v = tryParseObject(text.slice(i, end + 1));
    if (v !== null) { found = v; i = end; }
  }
  return found;
}

type Obj = Record<string, unknown>;
class Refuse extends Error {}
const refuse = (field: string, reason: string): never => { throw new Refuse(`answer: ${field}: ${reason}`); };
const isObj = (v: unknown): v is Obj => v !== null && typeof v === 'object' && !Array.isArray(v);
function text(o: Obj, key: string, field: string): string {
  const v = o[key];
  return typeof v === 'string' ? v : refuse(field, 'missing or not text');
}
function oneOf<T extends string>(o: Obj, key: string, field: string, list: readonly T[]): T {
  const v = text(o, key, field);
  return (list as readonly string[]).includes(v) ? (v as T) : refuse(field, `"${v}" is not one of ${list.join(', ')}`);
}

/**
 * stepIds: the failed steps that the case file shows; the answer must name each one time.
 * otherFailed: the failed steps of the scenario that the case file does not show (over the limit of 5);
 * the check drops such an entry of the answer and does not refuse it.
 */
export function checkAnswer(raw: unknown, c: Case, stepIds: string[], otherFailed: string[] = []): { answer: Answer } | { error: string } {
  try {
    if (!isObj(raw)) return { error: 'answer: the answer is not a JSON object' };
    const klass = oneOf(raw, 'class', 'class', CLASSES);
    const confidence = oneOf(raw, 'confidence', 'confidence', CONFIDENCES as Answer['confidence'][]);
    const cause = text(raw, 'cause', 'cause');
    if (!isObj(raw.action)) refuse('action', 'missing or not an object');
    const act = raw.action as Obj;
    const action = { kind: oneOf(act, 'kind', 'action.kind', KINDS), detail: text(act, 'detail', 'action.detail') };

    if (!Array.isArray(raw.steps)) refuse('steps', 'missing or not a list');
    const all = (raw.steps as unknown[]).map((s, i) => {
      if (!isObj(s)) return refuse(`steps[${i}]`, 'not an object');
      return {
        id: text(s, 'id', `steps[${i}].id`),
        status: oneOf(s, 'status', `steps[${i}].status`, STATUSES),
        reading: text(s, 'reading', `steps[${i}].reading`),
      };
    });
    const wanted = c.kind === 'run' ? [] : stepIds;
    const extra = c.kind === 'run' ? [] : otherFailed;
    const steps = all.filter((s) => wanted.includes(s.id) || !extra.includes(s.id));
    const seen = steps.map((s) => s.id);
    for (const id of wanted) {
      const n = seen.filter((x) => x === id).length;
      if (n !== 1) refuse('steps', n === 0 ? `the failed step ${id} is missing` : `the step ${id} is named ${n} times`);
    }
    for (const id of seen) if (!wanted.includes(id)) refuse('steps', `${id} is not a failed step of this case`);

    if (!Array.isArray(raw.evidence)) refuse('evidence', 'missing or not a list');
    const evidence = (raw.evidence as unknown[]).map((e, i): Evidence => {
      if (!isObj(e)) return refuse(`evidence[${i}]`, 'not an object');
      return {
        root: oneOf(e, 'root', `evidence[${i}].root`, ROOTS),
        file: text(e, 'file', `evidence[${i}].file`),
        line: null,
        quote: text(e, 'quote', `evidence[${i}].quote`),
        says: text(e, 'says', `evidence[${i}].says`),
      };
    });

    let draft = raw.issueDraft;
    if (draft !== null && typeof draft !== 'string') refuse('issueDraft', 'missing, or not text or null');
    if (klass !== 'REAL_BUG' && typeof draft === 'string' && draft.trim() === '') draft = null;
    if (klass === 'REAL_BUG' && (draft === null || draft === undefined || String(draft).trim() === '')) {
      refuse('issueDraft', 'is needed for the class REAL_BUG');
    }
    if (klass !== 'REAL_BUG' && draft !== null) refuse('issueDraft', `must be null for the class ${klass}`);

    return { answer: { class: klass, confidence, cause, action, steps, evidence, issueDraft: draft as string | null } };
  } catch (e) {
    if (e instanceof Refuse) return { error: e.message };
    throw e;
  }
}
