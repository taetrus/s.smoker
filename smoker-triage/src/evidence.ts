import fs from 'node:fs';
import path from 'node:path';
import type { Evidence } from './answer.js';
import { resolveIn, Roots } from './roots.js';

const MIN_QUOTE = 8;
const MAX_WINDOW = 5;

const norm = (s: string): string => s.replace(/\s+/g, ' ').trim();

function findInLines(lines: string[], quote: string): number | null {
  const n = lines.map(norm);
  for (let i = 0; i < n.length; i++) {
    if (n[i] === '') continue;
    let joined = '';
    for (let k = 0; k < MAX_WINDOW && i + k < n.length; k++) {
      joined = k === 0 ? n[i] : joined + ' ' + n[i + k];
      const at = joined.indexOf(quote);
      if (at >= 0 && at < n[i].length) return i + 1;
    }
  }
  return null;
}

/** Each JSON string value, decoded, with the line where it starts. */
function findInJsonStrings(text: string, quote: string): number | null {
  let line = 1;
  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (ch === '\n') { line++; continue; }
    if (ch !== '"') continue;
    const startLine = line;
    let j = i + 1;
    while (j < text.length && text[j] !== '"') {
      if (text[j] === '\\') j++;
      if (text[j] === '\n') line++;
      j++;
    }
    if (j >= text.length) return null;
    try {
      const value = JSON.parse(text.slice(i, j + 1));
      if (typeof value === 'string' && norm(value).includes(quote)) return startLine;
    } catch { /* not a JSON string: skip */ }
    i = j;
  }
  return null;
}

function isFile(p: string): boolean {
  try {
    return fs.statSync(p).isFile();
  } catch {
    return false;
  }
}

/**
 * The real path of the evidence file. The file is relative to its root or absolute inside it.
 * A file that starts with the root name (input/changes.log) is also tried without that name,
 * when the path as written is not a file.
 */
function locate(roots: Roots, e: Evidence): string | null {
  const first = resolveIn(roots, e.root, e.file);
  if (first !== null && isFile(first)) return first;
  const m = /^([^\\/]+)[\\/]+(.+)$/.exec(e.file);
  if (m && m[1] === e.root) {
    const second = resolveIn(roots, e.root, m[2]);
    if (second !== null && isFile(second)) return second;
  }
  return null;
}

/** Checks the quote in the file. A found file gets its path relative to the root (with "/"). */
export function verifyEvidence(roots: Roots, e: Evidence): Evidence {
  const out: Evidence = { ...e, verified: false, line: null };
  const quote = typeof e.quote === 'string' ? norm(e.quote) : '';
  if (typeof e.file !== 'string') return out;
  const real = locate(roots, e);
  if (real === null) return out;
  out.file = path.relative(roots[e.root], real).split(path.sep).join('/');
  if (quote.length < MIN_QUOTE) return out;
  let text: string;
  try {
    text = fs.readFileSync(real, 'utf8');
  } catch { return out; }
  let line = findInLines(text.split(/\r\n|\r|\n/), quote);
  if (line === null && real.toLowerCase().endsWith('.json')) line = findInJsonStrings(text, quote);
  if (line !== null) { out.verified = true; out.line = line; }
  return out;
}
