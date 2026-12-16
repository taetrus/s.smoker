import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { applyEdit, CASES, Commit, Edit, machineNames, orders, revealingWords, scrub, stopChild } from '../src/scripts/case-edits.js';

const SRC = path.resolve(import.meta.dirname, '..', '..', 'smoker-demo', 'src', 'main', 'java');

function applyAll(files: Map<string, string>, edits: Edit[]) {
  for (const e of edits) {
    const f = path.join(SRC, e.file);
    const text = files.get(e.file) ?? fs.readFileSync(f, 'utf8');
    files.set(e.file, applyEdit(text, e));
  }
}

describe('case edits', () => {
  it('each edit of each case finds its text exactly once in the demo source', () => {
    for (const c of CASES) {
      const commits: Commit[] = [...c.noise, ...(c.change ? [c.change] : [])];
      for (const order of orders(commits.length, c.change !== null)) {
        const files = new Map<string, string>();
        expect(() => applyAll(files, c.base), `${c.id} base`).not.toThrow();
        for (const i of order) expect(() => applyAll(files, commits[i].edits), `${c.id} ${commits[i].message}`).not.toThrow();
      }
    }
  });
  it('orders never put the change first', () => {
    const all = orders(3, true);
    expect(all.length).toBe(4);
    for (const o of all) expect(o[0]).not.toBe(2);
    expect(orders(2, false).length).toBe(2);
  });
  it('applyEdit throws when the text is absent or occurs twice', () => {
    expect(applyEdit('a b c', { file: 'x', find: 'b', replace: 'B' })).toBe('a B c');
    expect(() => applyEdit('a b c', { file: 'x', find: 'z', replace: 'Z' })).toThrow(/0 times/);
    expect(() => applyEdit('a b b', { file: 'x', find: 'b', replace: 'B' })).toThrow(/2 times/);
  });
  it('applyEdit keeps $ patterns in the replace text as they are', () => {
    expect(applyEdit('a b', { file: 'x', find: 'b', replace: '$&$1' })).toBe('a $&$1');
  });
  it('scrub replaces each machine path', () => {
    const home = os.homedir();
    const text = `"/var/x/mc-1/bug-total/session/demo.log" "/private/var/x/mc-1/bug-total/a" ${home}/.m2 /opt/jdk-21.jdk/Contents/Home/bin/java`;
    const out = scrub(text, ['/var/x/mc-1/bug-total', '/private/var/x/mc-1/bug-total', home, '/opt/jdk-21.jdk']);
    expect(out).toBe('"/work/bug-total/session/demo.log" "/work/bug-total/a" /work/home/.m2 /work/jdk-21.jdk/Contents/Home/bin/java');
  });
  it('scrub replaces the longer path first', () => {
    expect(scrub('/a/b/c/d', ['/a/b', '/a/b/c'])).toBe('/work/c/d');
  });
  it('there are 8 cases, 2 for each class', () => {
    expect(CASES.length).toBe(8);
    const by = new Map<string, number>();
    for (const c of CASES) by.set(c.expected.class, (by.get(c.expected.class) ?? 0) + 1);
    expect(Object.fromEntries(by)).toEqual({ REAL_BUG: 2, GOLDEN_OUTDATED: 2, FLAKY: 2, ENVIRONMENT: 2 });
    expect(new Set(CASES.map((c) => c.id)).size).toBe(8);
  });
  it('the case folders are c01 to c08 and name no class (C-3)', () => {
    expect(CASES.map((c) => c.folder).sort()).toEqual(['c01', 'c02', 'c03', 'c04', 'c05', 'c06', 'c07', 'c08']);
    expect(revealingWords()).toEqual(expect.arrayContaining(['bug-total', 'env-before', 'REAL_BUG', 'FLAKY', 'GOLDEN_OUTDATED', 'ENVIRONMENT']));
  });
  it('each case has 2 or 3 noise commits', () => {
    for (const c of CASES) {
      expect(c.noise.length, c.id).toBeGreaterThanOrEqual(2);
      expect(c.noise.length, c.id).toBeLessThanOrEqual(3);
    }
  });
  it('each case has runs, scenarios and key files', () => {
    for (const c of CASES) {
      expect(c.runs.length, c.id).toBeGreaterThanOrEqual(2);
      expect(c.scenarios.length, c.id).toBeGreaterThanOrEqual(1);
      expect(c.expected.keyFiles.length, c.id).toBeGreaterThanOrEqual(1);
    }
  });
  it('env-locale has the same suite args in each run and the language only in the environment', () => {
    const c = CASES.find((x) => x.id === 'env-locale')!;
    const args = c.runs.map((r) => JSON.stringify(r.jvmArgs));
    expect(new Set(args).size).toBe(1);
    expect(args[0]).not.toMatch(/user\.(language|country)/);
    expect(c.runs.map((r) => r.env?.JAVA_TOOL_OPTIONS)).toEqual([
      '-Duser.language=en -Duser.country=US', '-Duser.language=en -Duser.country=US', '-Duser.language=tr -Duser.country=TR']);
    expect(c.noise.map((n) => n.message)).not.toContain('Rename a local variable in PilotFormatter');
  });
  it('an edit finds its text in a file with CRLF line ends and keeps CRLF', () => {
    const text = 'class A {\r\n  int a;\r\n  int b;\r\n}\r\n';
    const out = applyEdit(text, { file: 'A.java', find: '  int a;\n  int b;', replace: '  int a;\n  int c;' });
    expect(out).toBe('class A {\r\n  int a;\r\n  int c;\r\n}\r\n');
  });
  it('the Clear button comes after the unnamed button in the source', () => {
    const c = CASES.find((x) => x.id === 'golden-new-component')!;
    const files = new Map<string, string>();
    applyAll(files, c.change!.edits);
    const text = files.get('smoker/demo/DemoApp.java')!;
    expect(text.indexOf('clear.setName("demo.clear")')).toBeGreaterThan(text.indexOf('bottom.add(unnamed);'));
  });
  it('machineNames gives the user, the host and the short host, not the first part of an IP address', () => {
    expect(machineNames('kim', 'box.example.org')).toEqual(['kim', 'box.example.org', 'box']);
    expect(machineNames('kim', '192.168.1.5')).toEqual(['kim', '192.168.1.5']);
    expect(machineNames('kim', 'box')).toEqual(['kim', 'box']);
    expect(machineNames()).toContain(os.userInfo().username);
  });
  // Windows has no signals: kill() ends the process at once (TerminateProcess), so no SIGKILL can follow.
  it.skipIf(process.platform === 'win32')('stopChild kills a child that ignores SIGTERM', async () => {
    const child = spawn(process.execPath, ['-e', "process.on('SIGTERM', () => {}); console.log('up'); setInterval(() => {}, 1000)"],
      { stdio: ['ignore', 'pipe', 'ignore'] });
    await new Promise((r) => child.stdout!.once('data', r));
    await stopChild(child, 200);
    expect(child.signalCode).toBe('SIGKILL');
  });
  it('stopChild ends a child with SIGTERM when it obeys', async () => {
    const child = spawn(process.execPath, ['-e', "console.log('up'); setInterval(() => {}, 1000)"], { stdio: ['ignore', 'pipe', 'ignore'] });
    await new Promise((r) => child.stdout!.once('data', r));
    await stopChild(child, 5000);
    expect(child.signalCode).toBe('SIGTERM');
  });
});
