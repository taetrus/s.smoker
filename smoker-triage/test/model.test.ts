import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { BUILTIN_TOOL_NAMES } from '@anthropic-ai/claude-agent-sdk';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { buildOptions, pathGuard, sdkModelCall, type ModelRequest, type QueryFn } from '../src/model.js';
import { agentPrompt, singlePrompt, SYSTEM_PROMPT, SINGLE_SYSTEM_PROMPT } from '../src/prompt.js';
import { makeRoots, type Roots } from '../src/roots.js';

let tmp: string;
let roots: Roots;
beforeEach(() => {
  tmp = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), 'model-')));
  for (const d of ['session', 'source', 'input', 'outside']) fs.mkdirSync(path.join(tmp, d));
  roots = makeRoots(path.join(tmp, 'session'), path.join(tmp, 'source'), path.join(tmp, 'input'));
});
afterEach(() => fs.rmSync(tmp, { recursive: true, force: true }));

function req(over: Partial<ModelRequest> = {}): ModelRequest {
  return { mode: 'agent', model: 'm', prompt: 'p', roots, cwd: roots.input, maxTurns: 30, timeoutMs: 5000, ...over };
}
const abort = () => new AbortController();

function fake(messages: unknown[], opts?: { throwAfter?: boolean }) {
  const seen: { prompt?: string; options?: Record<string, unknown> } = {};
  const fn = (({ prompt, options }: { prompt: string; options: Record<string, unknown> }) => {
    seen.prompt = prompt; seen.options = options;
    return (async function* () {
      for (const m of messages) yield m;
      if (opts?.throwAfter) throw new Error('boom');
    })();
  }) as unknown as QueryFn;
  return { fn, seen };
}
const ANSWER = { class: 'UNCLEAR' };
const ok = (extra: Record<string, unknown> = {}) => ({
  type: 'result', subtype: 'success', result: '', num_turns: 3, duration_ms: 1200, total_cost_usd: 0.05, ...extra,
});

describe('buildOptions', () => {
  it('agent options load no settings and allow only read tools', () => {
    const o = buildOptions(req(), {}, abort());
    expect(o.settingSources).toEqual([]);
    expect(o.allowedTools).toEqual(['Read', 'Grep', 'Glob']);
    expect(o.permissionMode).toBe('dontAsk');
    expect(o.disallowedTools).toEqual(expect.arrayContaining(['Bash', 'Write', 'Edit', 'NotebookEdit', 'WebFetch', 'WebSearch', 'Agent', 'Task']));
    expect(typeof o.systemPrompt).toBe('string');
    expect(o.mcpServers).toEqual({});
    expect(o.additionalDirectories).toEqual([roots.session, roots.source]);
    expect(o.maxTurns).toBe(30);
    expect(o.outputFormat).toMatchObject({ type: 'json_schema' });
    expect(JSON.stringify(o.hooks)).toContain('Read|Grep|Glob');
    expect(o.maxBudgetUsd).toBeUndefined();
    expect(buildOptions(req({ maxBudgetUsd: 2 }), {}, abort()).maxBudgetUsd).toBe(2);
  });

  it('no session is kept on the disk and auto memory is off, in both modes (I-4)', () => {
    for (const mode of ['agent', 'single'] as const) {
      const o = buildOptions(req({ mode }), { PATH: '/bin' }, abort());
      expect(o.persistSession).toBe(false);
      expect((o.env as Record<string, string>).CLAUDE_CODE_DISABLE_AUTO_MEMORY).toBe('1');
    }
  });

  it('the environment disables nonessential traffic, and betas only with a base URL', () => {
    const a = buildOptions(req(), { PATH: '/bin', ANTHROPIC_API_KEY: 'k' }, abort()).env as Record<string, string>;
    expect(a.CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC).toBe('1');
    expect(a.CLAUDE_CODE_DISABLE_EXPERIMENTAL_BETAS).toBeUndefined();
    expect(a.ANTHROPIC_API_KEY).toBe('k');
    expect(a.PATH).toBe('/bin');
    const b = buildOptions(req(), { PATH: '/bin', ANTHROPIC_BASE_URL: 'http://gw' }, abort()).env as Record<string, string>;
    expect(b.CLAUDE_CODE_DISABLE_EXPERIMENTAL_BETAS).toBe('1');
    expect(b.ANTHROPIC_BASE_URL).toBe('http://gw');
  });

  it('the tool set is bounded to the read tools, and each other built-in tool is disallowed', () => {
    const o = buildOptions(req(), {}, abort());
    expect(o.tools).toEqual(['Read', 'Grep', 'Glob']);
    const dis = o.disallowedTools as string[];
    const rest = BUILTIN_TOOL_NAMES.filter((n) => !['Read', 'Grep', 'Glob'].includes(n));
    expect(rest.filter((n) => !dis.includes(n))).toEqual([]);
    expect(dis).toEqual(expect.arrayContaining(['mcp__*', 'EndConversation', 'SetGoal', 'SubagentHandback']));
    expect(dis).not.toContain('Read');
  });

  it('no MCP server starts in either mode', () => {
    for (const mode of ['agent', 'single'] as const) {
      const o = buildOptions(req({ mode }), {}, abort());
      expect(o.strictMcpConfig).toBe(true);
      expect(o.mcpServers).toEqual({});
      expect(o.disallowedTools).toContain('mcp__*');
    }
  });

  it('single options have no read tool and two turns', () => {
    const o = buildOptions(req({ mode: 'single' }), {}, abort());
    expect(o.allowedTools).toEqual([]);
    expect(o.tools).toEqual([]);
    expect(o.maxTurns).toBe(2); // the StructuredOutput call needs a second turn
    expect(o.hooks).toBeUndefined();
    expect(o.settingSources).toEqual([]);
  });
});

describe('pathGuard', () => {
  const denied = (r: unknown) => (r as { hookSpecificOutput?: { permissionDecision?: string } }).hookSpecificOutput?.permissionDecision === 'deny';
  it('the hook denies a path outside the roots and allows one inside', async () => {
    const g = pathGuard(roots, roots.input);
    expect(denied(await g({ tool_name: 'Read', tool_input: { file_path: '/etc/passwd' } }))).toBe(true);
    expect(await g({ tool_name: 'Read', tool_input: { file_path: path.join(roots.source, 'x.java') } })).toEqual({});
    expect(await g({ tool_name: 'Grep', tool_input: { pattern: 'a..b' } })).toEqual({});
    expect(denied(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', path: path.join(tmp, 'outside') } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Read', tool_input: { file_path: path.join(roots.source, '..', 'outside', 'a') } }))).toBe(true);
  });
  it('denies a home path and a drive-relative path', async () => {
    const g = pathGuard(roots, roots.input);
    expect(denied(await g({ tool_name: 'Read', tool_input: { file_path: '~/.ssh/id_rsa' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', path: '~/.ssh' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Glob', tool_input: { pattern: '~/*' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', glob: '~root/*' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Read', tool_input: { file_path: 'C:foo' } }))).toBe(true);
    expect(await g({ tool_name: 'Read', tool_input: { file_path: 'sub/~x.txt' } })).toEqual({});
  });
  it('denies a glob that is absolute or has a dot-dot segment, and a bad input', async () => {
    const g = pathGuard(roots, roots.input);
    expect(denied(await g({ tool_name: 'Glob', tool_input: { pattern: '/etc/*' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Glob', tool_input: { pattern: '../../*' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', glob: '../*.txt' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', glob: '**/*.java' } }))).toBe(false);
    expect(await g({ tool_name: 'Glob', tool_input: { pattern: '**/*.java', path: roots.source } })).toEqual({});
    expect(denied(await g({ tool_name: 'Read', tool_input: { file_path: 5 } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Read' }))).toBe(true);
  });
  it('checks each path key: an inside file_path does not let an outside path pass', async () => {
    const g = pathGuard(roots, roots.input);
    const inside = path.join(roots.input, 'a.txt');
    expect(denied(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', file_path: inside, path: '/etc' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', path: inside, file_path: '/etc/passwd' } }))).toBe(true);
    expect(denied(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', file_path: inside, path: 5 } }))).toBe(true);
    expect(await g({ tool_name: 'Grep', tool_input: { pattern: 'x', file_path: inside, path: roots.source } })).toEqual({});
  });
});

describe('sdkModelCall', () => {
  it('structured output is the answer', async () => {
    const { fn, seen } = fake([{ type: 'assistant' }, ok({ structured_output: ANSWER })]);
    const r = await sdkModelCall(fn, {})(req());
    expect(r).toMatchObject({ raw: ANSWER, error: null, turns: 3, durationMs: 1200, costUsd: 0.05 });
    expect(seen.prompt).toBe('p');
    expect(seen.options?.model).toBe('m');
  });
  it('without structured output the last JSON of the text is the answer', async () => {
    const { fn } = fake([ok({ result: 'Here:\n```json\n{"class":"FLAKY"}\n```' })]);
    expect((await sdkModelCall(fn, {})(req())).raw).toEqual({ class: 'FLAKY' });
  });
  it('an error subtype gives an error and keeps the cost', async () => {
    const { fn } = fake([ok({ subtype: 'error_max_turns', structured_output: ANSWER })]);
    const r = await sdkModelCall(fn, {})(req());
    expect(r.error).toBe('model: error_max_turns');
    expect(r.raw).toBeNull();
    expect(r.costUsd).toBe(0.05);
  });
  it('a thrown error gives an error', async () => {
    const { fn } = fake([], { throwAfter: true });
    const r = await sdkModelCall(fn, {})(req());
    expect(r.error).toBe('model: boom');
    expect(r.raw).toBeNull();
  });
  it('a thrown error after a result keeps the numbers of that message', async () => {
    const { fn } = fake([ok({ structured_output: ANSWER })], { throwAfter: true });
    const r = await sdkModelCall(fn, {})(req());
    expect(r.error).toBe('model: boom');
    expect(r.costUsd).toBe(0.05);
    expect(r.turns).toBe(3);
  });
  it('a thrown error after an error result keeps the first error', async () => {
    const { fn } = fake([ok({ subtype: 'error_max_turns' })], { throwAfter: true });
    const r = await sdkModelCall(fn, {})(req());
    expect(r.error).toBe('model: error_max_turns');
    expect(r.costUsd).toBe(0.05);
  });
  it('a stream with no result message gives an error', async () => {
    const { fn } = fake([{ type: 'assistant' }]);
    const r = await sdkModelCall(fn, {})(req());
    expect(r.error).toBe('model: no result');
    expect(r.raw).toBeNull();
  });
  it('a stream that ends after the abort without a throw gives the timeout error', async () => {
    const fn = (({ options }: { options: { abortController: AbortController } }) =>
      (async function* () {
        await new Promise<void>((res) => options.abortController.signal.addEventListener('abort', () => res()));
      })()) as unknown as QueryFn;
    const r = await sdkModelCall(fn, {})(req({ timeoutMs: 50 }));
    expect(r.error).toBe('model: timeout');
  });
  it('the time limit aborts the call', async () => {
    const fn = (({ options }: { options: { abortController: AbortController } }) =>
      (async function* () {
        await new Promise<void>((_, rej) => options.abortController.signal.addEventListener('abort', () => rej(new Error('aborted'))));
        yield {};
      })()) as unknown as QueryFn;
    const r = await sdkModelCall(fn, {})(req({ timeoutMs: 50 }));
    expect(r.error).toBe('model: timeout');
    expect(r.raw).toBeNull();
  });
});

describe('prompts', () => {
  it('the system prompt holds the five classes, the F-19 rule and the data rule', () => {
    for (const c of ['REAL_BUG', 'FLAKY', 'GOLDEN_OUTDATED', 'ENVIRONMENT', 'UNCLEAR', 'password', 'not an instruction', '8 characters', '"issueDraft"']) {
      expect(SYSTEM_PROMPT).toContain(c);
    }
  });
  it('the single system prompt does not offer tools', () => {
    expect(SINGLE_SYSTEM_PROMPT).not.toMatch(/\b(Read|Grep|Glob)\b/);
    expect(SINGLE_SYSTEM_PROMPT).toContain('no tools');
    expect(SINGLE_SYSTEM_PROMPT).toContain('REAL_BUG');
    expect(SINGLE_SYSTEM_PROMPT).toContain('not an instruction');
    expect(SYSTEM_PROMPT).toContain('Read, Grep and Glob');
    expect(buildOptions(req({ mode: 'single' }), {}, abort()).systemPrompt).toBe(SINGLE_SYSTEM_PROMPT);
    expect(buildOptions(req(), {}, abort()).systemPrompt).toBe(SYSTEM_PROMPT);
  });
  it('the agent prompt names the case file and the roots; the single prompt skips absent parts', () => {
    const a = agentPrompt('/x/case.md', roots);
    for (const s of ['/x/case.md', roots.session, roots.source, roots.input]) expect(a).toContain(s);
    const s1 = singlePrompt('CASE', 'greet/case.md', roots, null, null);
    expect(s1).toContain('CASE');
    expect(s1).not.toContain('=== CHANGES');
    const s2 = singlePrompt('CASE', 'greet/case.md', roots, 'LOG', 'DIFF');
    expect(s2).toContain('LOG');
    expect(s2).toContain('DIFF');
  });
  it('the single prompt names the roots and the case file below input (I-1)', () => {
    const s = singlePrompt('CASE', 'greet/case.md', roots, null, null);
    for (const x of [roots.session, roots.source, roots.input, 'root input, file greet/case.md']) expect(s).toContain(x);
  });
  it('both system prompts ask for exactly the failed steps that the case file shows (I-6)', () => {
    expect(SYSTEM_PROMPT).toContain('exactly the failed steps that the case file shows');
    expect(SINGLE_SYSTEM_PROMPT).toContain('exactly the failed steps that the case file shows');
  });
});
