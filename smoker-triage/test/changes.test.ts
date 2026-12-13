import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { diffParts, termsOf, writeChanges } from '../src/changes.js';
import { TriageError } from '../src/types.js';

const git = (cwd: string, ...args: string[]) =>
  execFileSync('git', ['-c', 'user.email=t@example.org', '-c', 'user.name=t', '-c', 'commit.gpgsign=false', ...args], { cwd, encoding: 'utf8' });

function repo(): { dir: string; first: string } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'triage-git-'));
  git(dir, 'init', '-q');
  fs.writeFileSync(path.join(dir, 'a.txt'), 'one\n');
  git(dir, 'add', '.');
  git(dir, 'commit', '-q', '-m', 'first');
  const first = git(dir, 'rev-parse', 'HEAD').trim();
  fs.writeFileSync(path.join(dir, 'a.txt'), 'one\ntwo changed line\n');
  git(dir, 'commit', '-q', '-am', 'second commit message');
  return { dir, first };
}

describe('writeChanges', () => {
  it('writes log and diff of since..HEAD', () => {
    const { dir, first } = repo();
    const input = fs.mkdtempSync(path.join(os.tmpdir(), 'triage-in-'));
    const r = writeChanges(dir, first, input);
    expect(fs.readFileSync(r.log, 'utf8')).toContain('second commit message');
    expect(fs.readFileSync(r.diff, 'utf8')).toContain('+two changed line');
    expect(r.head).toBe(git(dir, 'rev-parse', 'HEAD').trim());
    expect(path.dirname(r.log)).toBe(input);
  });
  it('a wrong ref gives exit code 2 with the git text', () => {
    const { dir } = repo();
    const input = fs.mkdtempSync(path.join(os.tmpdir(), 'triage-in-'));
    try {
      writeChanges(dir, 'nope-ref', input);
      expect.unreachable();
    } catch (e) {
      expect(e).toBeInstanceOf(TriageError);
      expect((e as TriageError).exitCode).toBe(2);
      expect((e as TriageError).message).toMatch(/^triage: git:/);
    }
  });
});

const hunk = (n: number, text: string) => `@@ -${n},1 +${n},1 @@\n-old\n+${text}\n`;
const DIFF = 'diff --git a/x.txt b/x.txt\n--- a/x.txt\n+++ b/x.txt\n' + hunk(1, 'alpha') + hunk(10, 'greet beta') + hunk(20, 'gamma');

describe('diffParts', () => {
  it('keeps only hunks with a term', () => {
    const out = diffParts(DIFF, ['greet']);
    expect(out).toContain('diff --git a/x.txt');
    expect(out).toContain('greet beta');
    expect(out).not.toContain('alpha');
    expect(out).not.toContain('gamma');
  });
  it('cuts at the limit and says how many hunks are not shown', () => {
    const out = diffParts(DIFF, ['alpha', 'greet', 'gamma'], 100);
    expect(out).toContain('alpha');
    expect(out).not.toContain('gamma');
    expect(out).toMatch(/\(2 more hunks not shown\)\n?$/);
  });
});

describe('termsOf', () => {
  it('takes names and values from difference lines', () => {
    const t = termsOf('```\nCHANGED [#demo.frame]/#demo.greet .text: expected="Greet" actual="Say hello"\nMISSING [#demo.frame]/#demo.clear\n```\n');
    for (const x of ['demo.greet', 'greet', 'Greet', 'Say hello', 'demo.clear', 'clear']) expect(t).toContain(x);
    expect(t).not.toContain('text');
  });
  it('skips values shorter than 3 characters', () => {
    expect(termsOf('CHANGED [#a.b]/#a.c .x: expected="ab" actual="abc"')).not.toContain('ab');
  });
});
