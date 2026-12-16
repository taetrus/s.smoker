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

  // F-57: a job-result.json of another format was cast and gave a TypeError later.
  it('a job-result.json without a list of scenarios refuses', () => {
    const c = copy();
    for (const text of ['{}', '{"scenarios": 3}', '{"scenarios": [7]}', '{"scenarios": [{"name": "a", "status": "PASS"}]}', '[]']) {
      fs.writeFileSync(path.join(c.run, 'job-result.json'), text);
      expect(refusal(() => readRunFolder(c.run))).toBe(
        `triage: ${c.run}: job-result.json has not the format of the tool (a list "scenarios" with "key" and "status")`,
      );
    }
  });

  it('a scenario without a name passes the format check', () => {
    const c = copy();
    const file = path.join(c.run, 'job-result.json');
    const job = JSON.parse(fs.readFileSync(file, 'utf8')) as { scenarios: { name?: string }[] };
    delete job.scenarios[0].name;
    fs.writeFileSync(file, JSON.stringify(job));
    expect(readRunFolder(c.run).job.scenarios[0].name).toBeUndefined();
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

  it('--out in a session with a renamed suite file refuses (C-1)', () => {
    const tmp = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), 'triage-')));
    const session = path.join(tmp, 'session-renamed');
    fs.cpSync(path.resolve('test/fixtures/session-renamed'), session, { recursive: true });
    const run = path.join(session, 'runs', '20261202-100000');
    expect(refusal(() => startCheck(readRunFolder(run), path.join(session, 'triage-out'), tmp, false)))
      .toBe('triage: --out must be outside the session folder and the source folder');
    fs.writeFileSync(path.join(session, 'runs', '20261203-100000', 'job-progress.json'), '{}');
    expect(refusal(() => startCheck(readRunFolder(run), path.join(tmp, 'out'), path.join(tmp, 'src'), false))).toContain('20261203-100000');
  });

  it('--out in a run folder outside a session refuses', () => {
    const c = copy();
    const lone = path.join(path.dirname(c.session), 'lone-run');
    fs.cpSync(c.run, lone, { recursive: true });
    expect(refusal(() => startCheck(readRunFolder(lone), path.join(lone, 'out'), c.source, false)))
      .toBe('triage: --out must be outside the session folder and the source folder');
  });

  it('an --out folder named ..x in the session refuses', () => {
    const c = copy();
    // A folder "..x" inside the session is inside it; the check must not read "..x" as a parent step.
    expect(refusal(() => startCheck(readRunFolder(c.run), path.join(c.session, '..x'), c.source, false)))
      .toBe('triage: --out must be outside the session folder and the source folder');
  });
  it('a session folder inside --out refuses, and the session stays', () => {
    const tmp = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), 'triage-')));
    const out = path.join(tmp, 'out');
    const session = path.join(out, 'input', 'mysession');
    fs.cpSync(path.resolve('test/fixtures/session-a'), session, { recursive: true });
    const source = path.join(tmp, 'src');
    fs.mkdirSync(source);
    expect(refusal(() => startCheck(readRunFolder(path.join(session, 'runs', '20261203-100000')), out, source, true)))
      .toBe('triage: the session folder and the source folder must be outside --out');
    expect(fs.existsSync(path.join(session, 'session.json'))).toBe(true);
  });

  it('a source folder inside --out refuses', () => {
    const c = copy();
    const out = path.dirname(c.source);
    expect(refusal(() => startCheck(readRunFolder(c.run), out, c.source, false)))
      .toMatch(/--out must be outside|must be outside --out/);
    const other = path.join(path.dirname(c.session), 'o2');
    const src2 = path.join(other, 'input', 'src');
    fs.mkdirSync(src2, { recursive: true });
    expect(refusal(() => startCheck(readRunFolder(c.run), other, src2, false)))
      .toBe('triage: the session folder and the source folder must be outside --out');
  });
});
