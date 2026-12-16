#!/usr/bin/env node
// Makes the evaluation cases in smoker-triage/cases/ (spec 6.6). Needs the built jars, a display, Git and a JDK.
// Usage: node dist/scripts/make-cases.js [--case <folder or id>] [--out <folder>]
import { ChildProcess, spawn, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  applyEdit, CaseSpec, CASES, Commit, Edit, GENERATED, machineNames, orders, revealingWords, RunSpec, scrub, SESSION_NAME, stopChild,
} from './case-edits.js';

const REPO = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
const CLI_JAR = path.join(REPO, 'smoker-cli', 'target', 'smoker-cli.jar');
const AGENT_JAR = path.join(REPO, 'smoker-agent', 'target', 'smoker-agent.jar');
const DEMO_SRC = path.join(REPO, 'smoker-demo', 'src', 'main', 'java');
const JDK = process.env.SMOKER_JDK ?? '/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home';
const bin = (n: string) => path.join(JDK, 'bin', n);
const MAX_RUNS = 15;
const GIT = ['-c', 'user.email=t@example.org', '-c', 'user.name=t', '-c', 'commit.gpgsign=false'];
const LETTER: Record<string, string> = { PASS: 'P', FAIL: 'F', HANG: 'H', ERROR: 'E', NO_GOLDEN: 'N', SKIPPED: 'S' };

class CaseError extends Error {}

function sh(cmd: string, args: string[], cwd: string): string {
  const r = spawnSync(cmd, args, { cwd, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  if (r.status !== 0) throw new CaseError(`${path.basename(cmd)} ${args.slice(0, 3).join(' ')}: exit ${r.status}\n${r.stdout}${r.stderr}`);
  return r.stdout;
}

const git = (cwd: string, ...args: string[]) => sh('git', [...GIT, ...args], cwd);

function applyEdits(src: string, edits: Edit[]) {
  for (const e of edits) {
    const f = path.join(src, e.file);
    fs.writeFileSync(f, applyEdit(fs.readFileSync(f, 'utf8'), e));
  }
}

function commit(src: string, c: Commit) {
  applyEdits(src, c.edits);
  git(src, 'add', '-A');
  git(src, 'commit', '-q', '-m', c.message);
}

function javaFiles(dir: string): string[] {
  return fs.readdirSync(dir, { withFileTypes: true, recursive: true })
    .filter((d) => d.isFile() && d.name.endsWith('.java')).map((d) => path.join(d.parentPath, d.name)).sort();
}

function buildJar(work: string, src: string): string {
  const classes = path.join(work, 'classes');
  fs.rmSync(classes, { recursive: true, force: true });
  fs.mkdirSync(classes, { recursive: true });
  sh(bin('javac'), ['--release', '8', '-nowarn', '-encoding', 'UTF-8', '-d', classes, ...javaFiles(src)], work);
  const jar = path.join(work, 'build', 'demo.jar');
  fs.mkdirSync(path.dirname(jar), { recursive: true });
  fs.rmSync(jar, { force: true });
  sh(bin('jar'), ['--create', '--file', jar, '--main-class', 'smoker.demo.DemoApp', '-C', classes, '.'], work);
  return jar;
}

function freePort(): Promise<number> {
  return new Promise((resolve, reject) => {
    const s = net.createServer();
    s.once('error', reject);
    s.listen(0, '127.0.0.1', () => {
      const a = s.address();
      const port = typeof a === 'object' && a ? a.port : 0;
      s.close(() => resolve(port));
    });
  });
}

function canConnect(port: number): Promise<boolean> {
  return new Promise((resolve) => {
    const c = net.connect(port, '127.0.0.1');
    c.once('connect', () => { c.destroy(); resolve(true); });
    c.once('error', () => resolve(false));
  });
}

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

async function startSimulator(jar: string, port: number): Promise<ChildProcess> {
  const child = spawn(bin('java'), ['-cp', jar, 'smoker.demo.DemoSimulator', String(port)], { stdio: 'ignore' });
  for (let i = 0; i < 100; i++) {
    if (await canConnect(port)) return child;
    await sleep(100);
  }
  child.kill();
  throw new CaseError(`the simulator does not listen on ${port}`);
}

interface Ctx {
  spec: CaseSpec; work: string; src: string; session: string; home: string; jar: string; port: number;
}

const q = (s: string) => `"${s}"`;

function writeSuite(c: Ctx, run: RunSpec) {
  const jarText = c.spec.buildToken ? '{build}/demo.jar' : c.jar;
  const log = path.join(c.session, 'demo.log');
  const app = [q(bin('java')), ...(run.jvmArgs ?? []), `-Ddemo.log=${q(log)}`, '-jar', q(jarText)].join(' ');
  const suite: Record<string, unknown> = {
    app, workDir: c.session, agentConfig: { log, screenshots: 'off' }, scenarios: ['scenarios'],
  };
  if (c.spec.simulatorBefore) {
    suite.before = [{ command: `${q(bin('java'))} -cp ${q(jarText)} smoker.demo.DemoSimulator --send ${c.port} PING`, timeoutS: 20 }];
  }
  fs.writeFileSync(path.join(c.session, 'suite.json'), JSON.stringify(suite, null, 2) + '\n');
}

interface Job { scenarios: { key: string; dir: string | null; status: string; error?: string | null }[] }

function runIds(session: string): string[] {
  const runs = path.join(session, 'runs');
  return fs.existsSync(runs) ? fs.readdirSync(runs).filter((n) => /^\d{8}-\d{6}(-\d+)?$/.test(n)).sort() : [];
}

function readJob(session: string, id: string): Job | null {
  const f = path.join(session, 'runs', id, 'job-result.json');
  return fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, 'utf8')) as Job : null;
}

/** One run of the session; returns the run id and the job result. */
async function runOnce(c: Ctx, run: RunSpec): Promise<{ id: string; job: Job }> {
  writeSuite(c, run);
  const before = new Set(runIds(c.session));
  // A run id has a resolution of one second: wait so that two runs do not share a second.
  await sleep(1100);
  let sim: ChildProcess | null = null;
  if (run.before === 'simulator-up') sim = await startSimulator(c.jar, c.port);
  try {
    const r = spawnSync(bin('java'), ['-jar', CLI_JAR, 'run', '--session', c.session, '--agent', AGENT_JAR, '--home', c.home],
      { cwd: c.session, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, timeout: 300000, env: { ...process.env, ...(run.env ?? {}) } });
    const id = runIds(c.session).find((n) => !before.has(n));
    const job = id ? readJob(c.session, id) : null;
    if (!id || !job) throw new CaseError(`run: no result (exit ${r.status})\n${r.stdout}${r.stderr}`);
    return { id, job };
  } finally {
    if (sim) await stopChild(sim);
  }
}

function approve(c: Ctx, id: string, job: Job) {
  for (const s of job.scenarios) {
    if (s.status !== 'NO_GOLDEN' || !s.dir) continue;
    const file = path.join(c.session, 'scenarios', `${s.key}.json`);
    sh(bin('java'), ['-jar', CLI_JAR, 'approve', '--run', path.join(c.session, 'runs', id, s.dir), '--scenario', file], c.session);
  }
}

const letters = (job: Job) => job.scenarios.map((s) => LETTER[s.status] ?? '?').join('');

function history(c: Ctx): string {
  return runIds(c.session).map((id) => readJob(c.session, id)).filter((j): j is Job => !!j).map(letters).join(' ');
}

function historyDone(c: Ctx, want: string): boolean {
  const h = history(c).split(' ');
  const count = (s: string[], l: string) => s.filter((x) => x === l).length;
  const need = [...new Set(want.split(''))].every((l) => count(h, l) >= count(want.split(''), l));
  return need && h[h.length - 1] === want[want.length - 1];
}

function copyScenarios(c: Ctx) {
  const dir = path.join(c.session, 'scenarios');
  fs.mkdirSync(dir, { recursive: true });
  for (const s of c.spec.scenarios) {
    if (s.startsWith('gen:')) {
      const name = s.slice(4);
      fs.writeFileSync(path.join(dir, `${name}.json`), JSON.stringify(GENERATED[name], null, 2) + '\n');
      continue;
    }
    const from = path.join(REPO, s);
    fs.copyFileSync(from, path.join(dir, path.basename(from)));
    const golden = from.replace(/\.json$/, '.golden.json');
    if (fs.existsSync(golden)) fs.copyFileSync(golden, path.join(dir, path.basename(golden)));
  }
}

const SKIP = (name: string) => name.endsWith('.png') || name === 'run.lock' || name === 'cli-alive' || name.endsWith('.lck')
  || /^agent-\d+\.cfg$/.test(name) || name === 'report.html' || name === 'junit.xml';

function copyTree(from: string, to: string, skip: (name: string) => boolean) {
  fs.mkdirSync(to, { recursive: true });
  for (const d of fs.readdirSync(from, { withFileTypes: true })) {
    if (skip(d.name)) continue;
    const a = path.join(from, d.name);
    const b = path.join(to, d.name);
    if (d.isDirectory()) copyTree(a, b, skip);
    else if (d.isFile()) fs.copyFileSync(a, b);
  }
}

function allFiles(dir: string): string[] {
  return fs.readdirSync(dir, { withFileTypes: true, recursive: true })
    .filter((d) => d.isFile()).map((d) => path.join(d.parentPath, d.name));
}

const FORBIDDEN = ['/Users/', '/Library/Java', '/private/', '/var/folders', os.homedir(), ...machineNames()];

function machinePaths(work: string): string[] {
  // A macOS JDK home ends with Contents/Home: the folder above it gives the better name (temurin-21.jdk).
  const jdk = JDK.replace(/\/Contents\/Home\/?$/, '');
  const out = [work, REPO, jdk, os.homedir(), os.tmpdir()];
  for (const p of [...out]) {
    try { out.push(fs.realpathSync(p)); } catch { /* not there */ }
  }
  return out;
}

function scrubCase(dir: string, work: string) {
  const paths = machinePaths(work);
  for (const f of allFiles(dir)) {
    const buf = fs.readFileSync(f);
    if (buf.includes(0)) throw new CaseError(`a binary file in the case: ${f}`);
    const text = buf.toString('utf8');
    const out = scrub(text, paths);
    if (out !== text) fs.writeFileSync(f, out);
  }
  for (const f of allFiles(dir)) {
    const text = fs.readFileSync(f, 'utf8');
    const left = [...FORBIDDEN, ...paths].find((p) => text.includes(p));
    if (left) throw new CaseError(`a machine path stays in ${path.relative(dir, f)}: ${left}`);
  }
  for (const root of ['session', 'source', 'input']) {
    for (const f of allFiles(path.join(dir, root))) {
      const text = fs.readFileSync(f, 'utf8');
      const word = revealingWords().find((w) => text.includes(w));
      if (word) throw new CaseError(`a case name or class name stays in ${path.relative(dir, f)}: ${word}`);
    }
  }
}

function checkLast(spec: CaseSpec, job: Job) {
  if (spec.simulatorBefore) {
    const ok = job.scenarios.length > 0 && job.scenarios.every((s) => (s.error ?? '').startsWith('not run:'));
    if (!ok) throw new CaseError(`the last run has no 'not run:' errors: ${JSON.stringify(job.scenarios)}`);
    return;
  }
  if (!job.scenarios.some((s) => ['FAIL', 'ERROR', 'HANG'].includes(s.status))) {
    throw new CaseError(`the last run has no FAIL, ERROR or HANG: ${letters(job)}`);
  }
}

async function makeCase(spec: CaseSpec, workRoot: string, outRoot: string) {
  const t0 = Date.now();
  // The work folder ends with "case": the scrub makes each path of it /work/case/..., with no case name.
  const work = path.join(workRoot, spec.folder, 'case');
  const src = path.join(work, 'source');
  fs.cpSync(DEMO_SRC, src, { recursive: true });
  git(src, 'init', '-q', '-b', 'main');
  applyEdits(src, spec.base);
  git(src, 'add', '-A');
  git(src, 'commit', '-q', '-m', 'Base');
  git(src, 'tag', 'base');
  const commits: Commit[] = [...spec.noise, ...(spec.change ? [spec.change] : [])];
  const all = orders(commits.length, spec.change !== null);
  const order = all[Math.floor(Math.random() * all.length)];
  // Without a change, the noise commits come first, so that all runs use one build.
  if (!spec.change) for (const i of order) commit(src, commits[i]);
  const session = path.join(work, 'session');
  fs.mkdirSync(session, { recursive: true });
  const c: Ctx = { spec, work, src, session, home: path.join(work, 'home'), jar: buildJar(work, src), port: await freePort() };
  const sessionJson: Record<string, unknown> = { schemaVersion: 1, name: SESSION_NAME, keepRuns: 20 };
  if (spec.buildToken) sessionJson.build = { default: path.dirname(c.jar) };
  fs.writeFileSync(path.join(session, 'session.json'), JSON.stringify(sessionJson, null, 2) + '\n');
  copyScenarios(c);

  const say = (s: string) => console.log(`[${spec.folder} ${spec.id}] ${s}`);
  const early = spec.runs.slice(0, -1);
  for (let i = 0; i < early.length; i++) {
    const run = early[i];
    let r = await runOnce(c, run);
    // The approve needs a run that reached its golden (a WAIT_FOR that timed out gives FAIL).
    for (let k = 0; run.approveAfter && spec.untilHistory && letters(r.job).includes('F') && k < 4; k++) {
      say(`run ${r.id}: ${letters(r.job)} (removed; again, for the approve)`);
      fs.rmSync(path.join(c.session, 'runs', r.id), { recursive: true, force: true });
      r = await runOnce(c, run);
    }
    say(`run ${r.id}: ${letters(r.job)}`);
    if (run.approveAfter) approve(c, r.id, r.job);
  }
  if (spec.change) {
    for (const i of order) commit(src, commits[i]);
    c.jar = buildJar(work, src);
  }
  const last = spec.runs[spec.runs.length - 1];
  let r = await runOnce(c, last);
  say(`run ${r.id}: ${letters(r.job)}`);
  while (spec.untilHistory && !historyDone(c, spec.untilHistory)) {
    if (runIds(c.session).length >= MAX_RUNS) throw new CaseError(`the history ${history(c)} has not ${spec.untilHistory} after ${MAX_RUNS} runs`);
    r = await runOnce(c, last);
    say(`run ${r.id}: ${letters(r.job)}`);
  }
  checkLast(spec, r.job);

  const out = path.join(outRoot, spec.folder);
  fs.rmSync(out, { recursive: true, force: true });
  fs.mkdirSync(path.join(out, 'input'), { recursive: true });
  fs.writeFileSync(path.join(out, 'input', 'changes.log'), git(src, 'log', 'base..HEAD'));
  fs.writeFileSync(path.join(out, 'input', 'changes.diff'), git(src, 'diff', 'base..HEAD'));
  copyTree(src, path.join(out, 'source'), (n) => n === '.git');
  copyTree(session, path.join(out, 'session'), SKIP);
  fs.writeFileSync(path.join(out, 'expected.json'), JSON.stringify({ name: spec.id, ...spec.expected }, null, 2) + '\n');
  scrubCase(out, work);
  say(`history ${history(c)}; last run ${letters(r.job)} as expected; ${Math.round((Date.now() - t0) / 1000)} s`);
}

async function main(argv: string[]): Promise<number> {
  let only: string | null = null;
  let outRoot = path.join(REPO, 'smoker-triage', 'cases');
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--case' && i + 1 < argv.length) only = argv[++i];
    else if (argv[i] === '--out' && i + 1 < argv.length) outRoot = path.resolve(argv[++i]);
    else { console.error(`make-cases: unknown argument ${argv[i]}`); return 2; }
  }
  if (!fs.existsSync(CLI_JAR) || !fs.existsSync(AGENT_JAR)) {
    console.error('make-cases: build first: mvn -B package');
    return 2;
  }
  if (!fs.existsSync(bin('javac'))) {
    console.error(`make-cases: no JDK at ${JDK}: set SMOKER_JDK`);
    return 2;
  }
  const specs = only ? CASES.filter((c) => c.id === only || c.folder === only) : CASES;
  if (specs.length === 0) { console.error(`make-cases: no case ${only}`); return 2; }
  const workRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'make-cases-'));
  console.log(`make-cases: work folder ${workRoot}`);
  for (const spec of specs) {
    try {
      await makeCase(spec, workRoot, outRoot);
    } catch (e) {
      console.error(`make-cases: ${spec.id}: ${(e as Error).message}`);
      return 1;
    }
  }
  fs.rmSync(workRoot, { recursive: true, force: true });
  return 0;
}

process.exitCode = await main(process.argv.slice(2));
