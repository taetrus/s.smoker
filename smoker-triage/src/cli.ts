#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { query } from '@anthropic-ai/claude-agent-sdk';
import { renderTable, runEval } from './eval.js';
import { ModelCall, sdkModelCall } from './model.js';
import { triage } from './triage.js';
import { TriageError } from './types.js';

export interface Deps {
  call: ModelCall; env: NodeJS.ProcessEnv;
  stdout: { write(s: string): unknown }; stderr: { write(s: string): unknown };
}

const USAGE = `Usage:
  node dist/cli.js triage --run <run folder> --source <checkout> --out <folder>
       [--since <ref>] [--mode agent|single] [--model <id>]
       [--max-scenarios 5] [--max-turns 30] [--max-cost 1.00] [--ignore-unfinished]
  node dist/cli.js eval [--mode agent|single] [--model <id>] [--case <id>] [--repeat 3] [--cases <folder>] [--out <folder>]
       [--max-cost 1.00]
  The model comes from --model or the environment variable ANTHROPIC_MODEL.
  --max-cost is the cost limit of each model call in USD.
  Exit codes: 0 the report exists; 1 no case got a valid answer; 2 a wrong argument or a refused start.
`;

const VALUE = new Set(['--case', '--repeat', '--cases', '--run', '--source', '--since', '--out', '--mode', '--model', '--max-scenarios', '--max-turns', '--max-cost']);
const FLAGS = new Set(['--ignore-unfinished']);

function whole(name: string, v: string): number {
  if (!/^[1-9]\d*$/.test(v)) throw new TriageError(`triage: ${name} needs a positive whole number: ${v}`, 2);
  return Number(v);
}

function parse(args: string[]): Map<string, string> {
  const m = new Map<string, string>();
  for (let i = 0; i < args.length; i++) {
    const a = args[i];
    if (FLAGS.has(a)) m.set(a, 'true');
    else if (VALUE.has(a)) {
      const v = args[++i];
      if (v === undefined || v.startsWith('--')) throw new TriageError(`triage: ${a} needs a value`, 2);
      m.set(a, v);
    } else throw new TriageError(`triage: unknown argument ${a}`, 2);
  }
  return m;
}

const DEFAULT_MAX_COST = 1;

/** --max-cost: a positive number in USD, for example 0.5 or 2. */
function maxCost(a: Map<string, string>): number {
  if (!a.has('--max-cost')) return DEFAULT_MAX_COST;
  const v = a.get('--max-cost')!;
  const n = Number(v);
  if (!/^\d+(\.\d+)?$/.test(v) || !(n > 0)) throw new TriageError(`triage: --max-cost needs a positive number of USD: ${v}`, 2);
  return n;
}

/** The URL without its user and password part (`user:pass@`). */
function withoutUserInfo(url: string): string {
  return url.replace(/^([A-Za-z][A-Za-z0-9+.-]*:\/\/)[^/?#]*@/, '$1');
}

/** The model call that writes the endpoint line one time, before the first call (the whole environment goes to the SDK child). */
function withEndpointLine(deps: Deps): ModelCall {
  let said = false;
  return async (req) => {
    if (!said) {
      said = true;
      const url = deps.env.ANTHROPIC_BASE_URL;
      deps.stderr.write(`triage: model endpoint: ${url ? withoutUserInfo(url) : 'the public API (ANTHROPIC_BASE_URL is not set)'}\n`);
    }
    return deps.call(req);
  };
}

const PACKAGE = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

async function evalCommand(args: string[], deps: Deps): Promise<number> {
  const a = parse(args);
  const mode = a.get('--mode') ?? 'agent';
  if (mode !== 'agent' && mode !== 'single') throw new TriageError(`triage: --mode must be agent or single: ${mode}`, 2);
  const model = a.get('--model') ?? deps.env.ANTHROPIC_MODEL;
  if (!model) throw new TriageError('triage: no model: give --model or set ANTHROPIC_MODEL', 2);
  const repeat = a.has('--repeat') ? whole('--repeat', a.get('--repeat')!) : 3;
  const outDir = path.resolve(a.get('--out') ?? path.join(PACKAGE, 'eval-out'));
  const maxCostUsd = maxCost(a);
  const r = await runEval({
    casesDir: path.resolve(a.get('--cases') ?? path.join(PACKAGE, 'cases')), outDir, mode, model, repeat, only: a.get('--case'),
    maxCostUsd, progress: (line) => deps.stderr.write(`${line}\n`),
  }, withEndpointLine(deps));
  deps.stdout.write(`${renderTable(r)}\n${path.join(outDir, `eval-table-${mode}.md`)}\n${path.join(outDir, `eval-result-${mode}.json`)}\n`);
  return 0;
}

export async function main(argv: string[], deps: Deps): Promise<number> {
  try {
    const [cmd, ...rest] = argv;
    if (cmd === 'eval') return await evalCommand(rest, deps);
    if (cmd !== 'triage') throw new TriageError(cmd === undefined ? 'triage: no command' : `triage: unknown command ${cmd}`, 2);
    const a = parse(rest);
    for (const k of ['--run', '--source', '--out']) if (!a.has(k)) throw new TriageError(`triage: ${k} is missing`, 2);
    const mode = a.get('--mode') ?? 'agent';
    if (mode !== 'agent' && mode !== 'single') throw new TriageError(`triage: --mode must be agent or single: ${mode}`, 2);
    const model = a.get('--model') ?? deps.env.ANTHROPIC_MODEL;
    if (!model) throw new TriageError('triage: no model: give --model or set ANTHROPIC_MODEL', 2);
    const maxScenarios = a.has('--max-scenarios') ? whole('--max-scenarios', a.get('--max-scenarios')!) : 5;
    const maxTurns = a.has('--max-turns') ? whole('--max-turns', a.get('--max-turns')!) : 30;
    const maxCostUsd = maxCost(a);
    const out = path.resolve(a.get('--out')!);
    let r: Awaited<ReturnType<typeof triage>>;
    try {
      r = await triage({
        run: a.get('--run')!, source: a.get('--source')!, since: a.get('--since') ?? null, out, mode, model,
        maxScenarios, maxTurns, maxCostUsd, ignoreUnfinished: a.has('--ignore-unfinished'), timeoutMs: 600000,
      }, withEndpointLine(deps));
    } catch (e) {
      if (e instanceof TriageError) { deps.stderr.write(`${e.message}\n`); return e.exitCode; }
      throw e;
    }
    deps.stdout.write(`${path.join(out, 'triage.md')}\n${path.join(out, 'triage.json')}\n`);
    for (const c of r.report.cases) {
      const ev = c.evidence ?? [];
      deps.stdout.write(`${c.scenario} ${c.class ?? 'ERROR'} (${ev.filter((e) => e.verified).length}/${ev.length} evidence verified)\n`);
    }
    return r.exitCode;
  } catch (e) {
    if (e instanceof TriageError) {
      deps.stderr.write(`${e.message}\n${USAGE}`);
      return e.exitCode;
    }
    deps.stderr.write(`triage: ${e instanceof Error ? e.message : String(e)}\n`);
    return 2;
  }
}

function isEntry(): boolean {
  try {
    return process.argv[1] !== undefined && import.meta.url === pathToFileURL(fs.realpathSync(process.argv[1])).href;
  } catch { return false; }
}

if (isEntry()) {
  main(process.argv.slice(2), { call: sdkModelCall(query, process.env), env: process.env, stdout: process.stdout, stderr: process.stderr })
    .then((code) => { process.exitCode = code; });
}
