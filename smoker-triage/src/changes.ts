import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { TriageError } from './types.js';

function git(source: string, args: string[]): string {
  try {
    return execFileSync('git', ['-C', source, ...args], { encoding: 'utf8', maxBuffer: 256 * 1024 * 1024, stdio: ['ignore', 'pipe', 'pipe'] });
  } catch (e) {
    const err = e as { stderr?: string | Buffer; message: string };
    const text = (err.stderr ? String(err.stderr) : err.message).trim();
    throw new TriageError(`triage: git: ${text}`, 2);
  }
}

export function writeChanges(source: string, since: string, inputDir: string): { log: string; diff: string; head: string } {
  if (since === '' || since.startsWith('-')) throw new TriageError(`triage: --since is not a Git ref: ${since}`, 2);
  const range = `${since}..HEAD`;
  const log = git(source, ['log', '--no-color', range]);
  const diff = git(source, ['diff', '--no-color', '--no-ext-diff', '--no-textconv', range]);
  const head = git(source, ['rev-parse', 'HEAD']).trim();
  fs.mkdirSync(inputDir, { recursive: true });
  const logPath = path.join(inputDir, 'changes.log');
  const diffPath = path.join(inputDir, 'changes.diff');
  fs.writeFileSync(logPath, log);
  fs.writeFileSync(diffPath, diff);
  return { log: logPath, diff: diffPath, head };
}

export function diffParts(diff: string, terms: string[], limit = 30000): string {
  const hunks: { header: string; text: string }[] = [];
  let header = '';
  let current: string[] | null = null;
  let headerLines: string[] = [];
  const flush = () => {
    if (current) hunks.push({ header, text: current.join('\n') });
    current = null;
  };
  for (const line of diff.split('\n')) {
    if (line.startsWith('diff --git ')) {
      flush();
      headerLines = [line];
      header = '';
    } else if (line.startsWith('@@')) {
      flush();
      header = headerLines.join('\n');
      current = [line];
    } else if (current) {
      current.push(line);
    } else {
      headerLines.push(line);
    }
  }
  flush();
  const wanted = hunks.filter((h) => terms.some((t) => t !== '' && h.text.includes(t)));
  let out = '';
  let lastHeader = '';
  let shown = 0;
  for (const h of wanted) {
    const piece = (h.header !== lastHeader ? h.header + '\n' : '') + h.text.replace(/\n+$/, '') + '\n';
    if (out.length + piece.length > limit) break;
    out += piece;
    lastHeader = h.header;
    shown++;
  }
  const rest = wanted.length - shown;
  if (rest > 0) out += `(${rest} more hunks not shown)\n`;
  return out;
}

export function termsOf(caseText: string): string[] {
  const terms = new Set<string>();
  for (const line of caseText.split('\n')) {
    if (!/^\s*(CHANGED|MISSING|UNEXPECTED)\s/.test(line)) continue;
    const cut = line.search(/\s(expected|actual)="/);
    const head = cut < 0 ? line : line.slice(0, cut);
    for (const m of head.matchAll(/#([A-Za-z0-9_.$@-]+)/g)) {
      const name = m[1];
      terms.add(name);
      const dot = name.lastIndexOf('.');
      if (dot >= 0 && dot < name.length - 1) terms.add(name.slice(dot + 1));
    }
    for (const m of line.matchAll(/(?:expected|actual)="((?:[^"\\]|\\.)*)"/g)) {
      if (m[1].length >= 3) terms.add(m[1]);
    }
  }
  return [...terms];
}
