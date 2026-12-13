import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { readRunFolder } from '../src/runFolder.js';
import { startCheck } from '../src/startCheck.js';
import { TriageError } from '../src/types.js';

function copy(): { session: string; run: string; out: string; source: string } {
  const tmp = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), 'triage-')));
  const session = path.join(tmp, 'session-a');
  fs.cpSync(path.resolve('test/fixtures/session-a'), session, { recursive: true });
  const source = path.join(tmp, 'source');
  fs.mkdirSync(source);
  return { session, run: path.join(session, 'runs', '20261202-100000'), out: path.join(tmp, 'out'), source };
}

function refusal(fn: () => void): string {
  try {
    fn();
  } catch (e) {
    expect(e).toBeInstanceOf(TriageError);
    expect((e as TriageError).exitCode).toBe(2);
    return (e as TriageError).message;
  }
  throw new Error('no refusal');
}

describe('startCheck', () => {
  it('a clean run passes', () => {
    const c = copy();
    startCheck(readRunFolder(c.run), c.out, c.source, false);
  });

  it('job-progress.json in the run refuses', () => {
    const c = copy();
    fs.writeFileSync(path.join(c.run, 'job-progress.json'), '{}');
    expect(refusal(() => startCheck(readRunFolder(c.run), c.out, c.source, false)))
      .toBe('triage: the run 20261202-100000 is in progress (job-progress.json)');
  });

  it('job-progress.json in another run refuses and names it', () => {
    const c = copy();
    fs.writeFileSync(path.join(c.session, 'runs', '20261203-100000', 'job-progress.json'), '{}');
    const text = refusal(() => startCheck(readRunFolder(c.run), c.out, c.source, false));
    expect(text).toContain('20261203-100000');
    expect(text).toContain('--ignore-unfinished');
  });

  it('a run folder with only job-progress.json refuses and names it', () => {
    const c = copy();
    const other = path.join(c.session, 'runs', '20261204-100000');
    fs.mkdirSync(other);
    fs.writeFileSync(path.join(other, 'job-progress.json'), '{}');
    const text = refusal(() => startCheck(readRunFolder(c.run), c.out, c.source, false));
    expect(text).toContain('20261204-100000');
  });

  it('--ignore-unfinished passes another run', () => {
    const c = copy();
    fs.writeFileSync(path.join(c.session, 'runs', '20261203-100000', 'job-progress.json'), '{}');
    startCheck(readRunFolder(c.run), c.out, c.source, true);
  });

  it('record.json without record-result.json refuses', () => {
    const c = copy();
    fs.mkdirSync(path.join(c.session, 'record'));
    fs.writeFileSync(path.join(c.session, 'record', 'record.json'), '{}');
    expect(refusal(() => startCheck(readRunFolder(c.run), c.out, c.source, false)))
      .toBe('triage: a recording of the session is in progress');
  });

  it('record.json with record-result.json passes', () => {
    const c = copy();
    fs.mkdirSync(path.join(c.session, 'record'));
    fs.writeFileSync(path.join(c.session, 'record', 'record.json'), '{}');
    fs.writeFileSync(path.join(c.session, 'record', 'record-result.json'), '{}');
    startCheck(readRunFolder(c.run), c.out, c.source, false);
  });

  it('--out in the session folder refuses', () => {
    const c = copy();
    const text = refusal(() => startCheck(readRunFolder(c.run), path.join(c.session, 'triage', 'x'), c.source, false));
    expect(text).toBe('triage: --out must be outside the session folder and the source folder');
  });

  it('--out in the source folder refuses', () => {
    const c = copy();
    refusal(() => startCheck(readRunFolder(c.run), path.join(c.source, 'out'), c.source, false));
  });

  it('--out equal to the source folder refuses', () => {
    const c = copy();
    refusal(() => startCheck(readRunFolder(c.run), c.source, c.source, false));
  });
});
