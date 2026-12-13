#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { query } from '@anthropic-ai/claude-agent-sdk';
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
       [--max-scenarios 5] [--max-turns 30] [--ignore-unfinished]
  The model comes from --model or the environment variable ANTHROPIC_MODEL.
  Exit codes: 0 the report exists; 1 no case got a valid answer; 2 a wrong argument or a refused start.
`;

const VALUE = new Set(['--run', '--source', '--since', '--out', '--mode', '--model', '--max-scenarios', '--max-turns']);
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

export async function main(argv: string[], deps: Deps): Promise<number> {
  try {
    const [cmd, ...rest] = argv;
    if (cmd === 'eval') throw new TriageError('triage: the command eval is not built yet', 2);
    if (cmd !== 'triage') throw new TriageError(cmd === undefined ? 'triage: no command' : `triage: unknown command ${cmd}`, 2);
    const a = parse(rest);
    for (const k of ['--run', '--source', '--out']) if (!a.has(k)) throw new TriageError(`triage: ${k} is missing`, 2);
    const mode = a.get('--mode') ?? 'agent';
    if (mode !== 'agent' && mode !== 'single') throw new TriageError(`triage: --mode must be agent or single: ${mode}`, 2);
    const model = a.get('--model') ?? deps.env.ANTHROPIC_MODEL;
    if (!model) throw new TriageError('triage: no model: give --model or set ANTHROPIC_MODEL', 2);
    const maxScenarios = a.has('--max-scenarios') ? whole('--max-scenarios', a.get('--max-scenarios')!) : 5;
    const maxTurns = a.has('--max-turns') ? whole('--max-turns', a.get('--max-turns')!) : 30;
    const out = path.resolve(a.get('--out')!);
    let r;
    try {
      r = await triage({
        run: a.get('--run')!, source: a.get('--source')!, since: a.get('--since') ?? null, out, mode, model,
        maxScenarios, maxTurns, ignoreUnfinished: a.has('--ignore-unfinished'), timeoutMs: 600000,
      }, deps.call);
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
