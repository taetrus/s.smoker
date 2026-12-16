import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { appOutputs, goldenFile, listRuns, readRunFolder, readRunResult, scenarioFile } from '../src/runFolder.js';
import { TriageError } from '../src/types.js';

const session = path.resolve('test/fixtures/session-a');
const runDir = path.join(session, 'runs', '20261202-100000');

describe('runFolder', () => {
  it('reads the job, the suite result and the session', () => {
    const run = readRunFolder(runDir);
    expect(run.id).toBe('20261202-100000');
    expect(run.job.scenarios[0].status).toBe('FAIL');
    expect(run.session?.dir.endsWith('session-a')).toBe(true);
    expect(run.suite?.scenarios?.[0].attempts).toBe(2);
  });

  it('a folder without job-result.json gives exit code 2', () => {
    const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'triage-'));
    try {
      readRunFolder(tmp);
      expect.unreachable();
    } catch (e) {
      expect(e).toBeInstanceOf(TriageError);
      expect((e as TriageError).exitCode).toBe(2);
      expect((e as TriageError).message).toContain('has no job-result.json');
    }
  });

  it('a run folder outside a session has no session', () => {
    const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'triage-'));
    fs.cpSync(runDir, tmp, { recursive: true });
    expect(readRunFolder(tmp).session).toBeNull();
  });

  it('the scenario file comes from the suite layout before scenarioFile', () => {
    const run = readRunFolder(runDir);
    expect(scenarioFile(run, 'greet', '/old/greet.json')?.endsWith(path.join('session-a', 'scenarios', 'greet.json'))).toBe(true);
    expect(scenarioFile(run, 'nope', '/old/greet.json')).toBeNull();
    const fromResult = readRunResult(run, 'greet')!.scenarioFile!;
    expect(fromResult).toContain('/work/');
  });

  it('the golden file is beside the scenario file', () => {
    const run = readRunFolder(runDir);
    const sf = scenarioFile(run, 'greet')!;
    expect(goldenFile(sf)?.endsWith('greet.golden.json')).toBe(true);
    expect(goldenFile(path.join(session, 'scenarios', 'x.json'))).toBeNull();
  });

  it('appOutputs lists app-output-1.log', () => {
    const run = readRunFolder(runDir);
    expect(appOutputs(run, 'greet').map((p) => path.basename(p))).toEqual(['app-output-1.log']);
  });

  it('listRuns gives the three runs in order', () => {
    const run = readRunFolder(runDir);
    expect(listRuns(run.session!)).toEqual(['20261201-100000', '20261202-100000', '20261203-100000']);
  });

  it('a session with a renamed suite file in a subfolder is a session (C-1)', () => {
    const renamed = path.resolve('test/fixtures/session-renamed');
    const run = readRunFolder(path.join(renamed, 'runs', '20261202-100000'));
    expect(run.session?.dir).toBe(renamed);
    expect(run.session?.suiteFile).toBe(path.join(renamed, 'conf', 'main-suite.json'));
    expect(scenarioFile(run, 'greet', '/old/greet.json')).toBe(path.join(renamed, 'scenarios', 'greet.json'));
    expect(listRuns(run.session!)).toEqual(['20261201-100000', '20261202-100000', '20261203-100000']);
  });

  it('a session without its suite file is still a session', () => {
    const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'triage-'));
    fs.cpSync(session, tmp, { recursive: true });
    fs.rmSync(path.join(tmp, 'suite.json'));
    const run = readRunFolder(path.join(tmp, 'runs', '20261202-100000'));
    expect(run.session?.dir).toBe(tmp);
    expect(run.session?.scenarioEntries).toEqual([]);
  });
});
