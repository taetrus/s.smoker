import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Evidence } from '../src/answer.js';
import { verifyEvidence } from '../src/evidence.js';
import { makeRoots, Roots } from '../src/roots.js';

let tmp: string;
let roots: Roots;
const w = (root: string, f: string, s: string) => fs.writeFileSync(path.join(tmp, root, f), s);
const ev = (root: Evidence['root'], file: string, quote: string): Evidence => ({ root, file, line: 99, quote, says: 's' });
beforeEach(() => {
  tmp = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), 'ev-')));
  for (const d of ['session', 'source', 'input']) fs.mkdirSync(path.join(tmp, d));
  roots = makeRoots(path.join(tmp, 'session'), path.join(tmp, 'source'), path.join(tmp, 'input'));
});
afterEach(() => fs.rmSync(tmp, { recursive: true, force: true }));

describe('verifyEvidence', () => {
  it('an exact quote is verified with its line', () => {
    w('source', 'A.java', 'one\ntwo\nbutton reads Say hello\nfour\n');
    expect(verifyEvidence(roots, ev('source', 'A.java', 'button reads Say hello'))).toMatchObject({ verified: true, line: 3 });
  });
  it('other white space is still verified', () => {
    w('source', 'A.java', 'a\n  button   reads\tSay hello  \n');
    expect(verifyEvidence(roots, ev('source', 'A.java', 'button reads  Say\nhello'))).toMatchObject({ verified: true, line: 2 });
  });
  it('a quote over two lines is verified at its first line', () => {
    w('source', 'A.java', 'x\nfirst part of it\nsecond part here\ny\n');
    expect(verifyEvidence(roots, ev('source', 'A.java', 'part of it second part'))).toMatchObject({ verified: true, line: 2 });
  });
  it('a json-escaped quote is found in the decoded string', () => {
    w('session', 'run-result.json', '{\n  "differences": [\n    "CHANGED [#demo.frame]/#demo.greet .text: expected=\\"Greet\\" actual=\\"Say hello\\""\n  ]\n}\n');
    expect(verifyEvidence(roots, ev('session', 'run-result.json', 'expected="Greet" actual="Say hello"')))
      .toMatchObject({ verified: true, line: 3 });
  });
  it('a seven-character quote is not verified', () => {
    w('source', 'A.java', 'abcdefg and more\n');
    expect(verifyEvidence(roots, ev('source', 'A.java', 'abcdefg'))).toMatchObject({ verified: false, line: null });
  });
  it('a quote of only spaces is not verified', () => {
    w('source', 'A.java', 'a          b\n\n\n          \n');
    expect(verifyEvidence(roots, ev('source', 'A.java', '            ')).verified).toBe(false);
  });
  it('an absent file is not verified', () => {
    expect(verifyEvidence(roots, ev('source', 'None.java', 'some long quote')).verified).toBe(false);
  });
  it('a file outside its root is not verified', () => {
    fs.writeFileSync(path.join(tmp, 'secret.txt'), 'the secret quote here\n');
    expect(verifyEvidence(roots, ev('source', '../secret.txt', 'the secret quote here')).verified).toBe(false);
    expect(verifyEvidence(roots, ev('source', path.join(tmp, 'secret.txt'), 'the secret quote here')).verified).toBe(false);
  });
  it('an absolute file inside its root is verified', () => {
    w('source', 'A.java', 'abc def ghi jkl\n');
    expect(verifyEvidence(roots, ev('source', path.join(tmp, 'source', 'A.java'), 'def ghi jkl')).verified).toBe(true);
  });
  it('a quote from case.md (root input) is verified', () => {
    fs.mkdirSync(path.join(tmp, 'input', 'greet'));
    w('input', 'greet/case.md', '# greet\n\nstep s003 FAIL\n');
    expect(verifyEvidence(roots, ev('input', 'greet/case.md', 'step s003 FAIL'))).toMatchObject({ verified: true, line: 3 });
  });
  it('the line of the model is ignored', () => {
    w('source', 'A.java', 'x\nabcdefghij\n');
    expect(verifyEvidence(roots, ev('source', 'A.java', 'abcdefghij')).line).toBe(2);
  });
  it('a file that starts with its root name is found, and the stored file is relative to the root (I-1)', () => {
    fs.mkdirSync(path.join(tmp, 'session', 'runs'));
    w('session', 'runs/r.log', 'the line of the session log\n');
    w('input', 'changes.log', 'Greet button reads Say hello\n');
    expect(verifyEvidence(roots, ev('input', 'input/changes.log', 'Greet button reads'))).toMatchObject({ verified: true, file: 'changes.log', line: 1 });
    expect(verifyEvidence(roots, ev('session', 'session/runs/r.log', 'line of the session'))).toMatchObject({ verified: true, file: 'runs/r.log' });
    expect(verifyEvidence(roots, ev('input', path.join(tmp, 'input', 'changes.log'), 'Greet button reads')))
      .toMatchObject({ verified: true, file: 'changes.log' });
  });
  it('a file in a real folder named like the root is taken first', () => {
    fs.mkdirSync(path.join(tmp, 'input', 'input'));
    w('input', 'input/changes.log', 'the inner file of the input folder\n');
    expect(verifyEvidence(roots, ev('input', 'input/changes.log', 'inner file of the input'))).toMatchObject({ verified: true, file: 'input/changes.log' });
  });
});
