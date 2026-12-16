import { BUILTIN_TOOL_NAMES, type query } from '@anthropic-ai/claude-agent-sdk';
import { ANSWER_SCHEMA, lastJsonObject } from './answer.js';
import { SINGLE_SYSTEM_PROMPT, SYSTEM_PROMPT } from './prompt.js';
import { insideRoots, type Roots } from './roots.js';

export interface ModelRequest {
  mode: 'agent' | 'single'; model: string; prompt: string; roots: Roots; cwd: string;
  maxTurns: number; timeoutMs: number; maxBudgetUsd?: number;
}
export interface ModelReply {
  raw: unknown | null; text: string; turns: number; durationMs: number; costUsd: number | null; error: string | null;
}
export type ModelCall = (req: ModelRequest) => Promise<ModelReply>;
export type QueryFn = typeof query;

const READ_TOOLS = ['Read', 'Grep', 'Glob'];
/**
 * Each built-in tool of the installed SDK except the read tools (so a tool that a later SDK adds is denied too),
 * `Task` (the old name of `Agent`) and each MCP tool.
 */
export const DISALLOWED_TOOLS: string[] = [
  ...BUILTIN_TOOL_NAMES.filter((n) => !READ_TOOLS.includes(n)), 'Task', 'mcp__*',
];

const DENY_REASON = 'triage: the path is outside the session, source and input folders';
const deny = {
  hookSpecificOutput: { hookEventName: 'PreToolUse', permissionDecision: 'deny', permissionDecisionReason: DENY_REASON },
};

function badPattern(p: unknown): boolean {
  if (typeof p !== 'string') return false;
  return /^([\\/]|[A-Za-z]:|~)/.test(p) || p.split(/[\\/]+/).includes('..');
}

const PATH_KEYS = ['file_path', 'path', 'notebook_path'];

export function pathGuard(roots: Roots, cwd: string): (input: unknown) => Promise<unknown> {
  return async (input) => {
    const i = input as { tool_name?: unknown; tool_input?: unknown } | null;
    const ti = i?.tool_input;
    if (ti === null || typeof ti !== 'object') return deny;
    const t = ti as Record<string, unknown>;
    // Each path key that is present must be a path inside the roots.
    for (const key of PATH_KEYS) {
      const p = t[key];
      if (p !== undefined && (typeof p !== 'string' || p.startsWith('~') || /^[A-Za-z]:(?![\\/])/.test(p) || !insideRoots(roots, p, cwd))) return deny;
    }
    // A glob that is absolute or has a ".." segment can leave the roots. (The Grep pattern is a regex: not checked.)
    if (badPattern(t.glob)) return deny;
    if (i?.tool_name === 'Glob' && badPattern(t.pattern)) return deny;
    return {};
  };
}

export function buildOptions(req: ModelRequest, env: NodeJS.ProcessEnv, abort: AbortController): Record<string, unknown> {
  const e: Record<string, string | undefined> = {
    ...env, CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC: '1', CLAUDE_CODE_DISABLE_AUTO_MEMORY: '1',
  };
  if (env.ANTHROPIC_BASE_URL) e.CLAUDE_CODE_DISABLE_EXPERIMENTAL_BETAS = '1';
  const o: Record<string, unknown> = {
    model: req.model,
    systemPrompt: req.mode === 'agent' ? SYSTEM_PROMPT : SINGLE_SYSTEM_PROMPT,
    settingSources: [],
    persistSession: false,
    permissionMode: 'dontAsk',
    mcpServers: {},
    strictMcpConfig: true,
    cwd: req.cwd,
    outputFormat: { type: 'json_schema', schema: ANSWER_SCHEMA },
    abortController: abort,
    env: e,
  };
  if (req.maxBudgetUsd !== undefined) o.maxBudgetUsd = req.maxBudgetUsd;
  if (req.mode === 'agent') {
    o.allowedTools = READ_TOOLS;
    o.tools = READ_TOOLS;
    o.disallowedTools = DISALLOWED_TOOLS;
    o.additionalDirectories = [req.roots.session, req.roots.source];
    o.maxTurns = req.maxTurns;
    o.hooks = {
      PreToolUse: [{ matcher: 'Read|Grep|Glob', hooks: [pathGuard(req.roots, req.cwd)], onFailure: 'block' }],
    };
  } else {
    o.allowedTools = [];
    o.tools = [];
    o.disallowedTools = [...DISALLOWED_TOOLS, ...READ_TOOLS];
    o.maxTurns = 2; // one answer turn; the SDK returns structured output through a tool call that needs a second turn
  }
  return o;
}

export function sdkModelCall(queryFn: QueryFn, env: NodeJS.ProcessEnv): ModelCall {
  return async (req) => {
    const abort = new AbortController();
    const started = Date.now();
    const timer = setTimeout(() => abort.abort(), req.timeoutMs);
    let gotResult = false;
    const reply: ModelReply = { raw: null, text: '', turns: 0, durationMs: 0, costUsd: null, error: null };
    try {
      const options = buildOptions(req, env, abort);
      const stream = (queryFn as unknown as (a: { prompt: string; options: unknown }) => AsyncIterable<Record<string, unknown>>)(
        { prompt: req.prompt, options });
      for await (const m of stream) {
        if (m.type !== 'result') continue;
        gotResult = true;
        reply.turns = typeof m.num_turns === 'number' ? m.num_turns : 0;
        reply.durationMs = typeof m.duration_ms === 'number' ? m.duration_ms : 0;
        reply.costUsd = typeof m.total_cost_usd === 'number' ? m.total_cost_usd : null;
        reply.text = typeof m.result === 'string' ? m.result : '';
        if (m.subtype !== 'success') { reply.error = `model: ${String(m.subtype)}`; reply.raw = null; continue; }
        reply.error = null;
        reply.raw = m.structured_output ?? lastJsonObject(reply.text);
      }
    } catch (err) {
      reply.raw = null;
      // An error result before the throw is the first error: keep it.
      if (reply.error === null) {
        reply.error = abort.signal.aborted ? 'model: timeout' : `model: ${err instanceof Error ? err.message : String(err)}`;
      }
    } finally {
      clearTimeout(timer);
    }
    if (!gotResult && reply.error === null) reply.error = abort.signal.aborted ? 'model: timeout' : 'model: no result';
    if (reply.durationMs === 0) reply.durationMs = Date.now() - started;
    return reply;
  };
}
