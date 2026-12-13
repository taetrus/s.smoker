# Handoff: failure triage agent for s.smoker (Claude Agent SDK)

Source: a claude.ai chat on 2026-12-13. Read this file, then `CLAUDE.md`, then start with
`superpowers:brainstorming`. Do not write code before the owner approves a design.

## Goal

When a smoke run fails, an agent reads the evidence of the run and writes a triage report:

- **Class:** `REAL_BUG` | `FLAKY` | `GOLDEN_OUTDATED` | `ENVIRONMENT` (for example a simulator or a machine problem)
- **Evidence:** the files and lines that support the class (snapshot diff, `junit.xml`, `report.html`,
  application log, EDT watchdog output, the scenario step)
- **Likely cause** and a **next action** (fix, re-run, approve the golden, ignore the field with `ignore.fields`)
- Optional: a Jira issue draft (Markdown) for `REAL_BUG`

This is an experiment to find out whether the Claude Agent SDK is useful for us. It is not a committed feature.

## Why the Agent SDK fits here

- The evidence is many files of different kinds. The SDK's built-in `Read`, `Grep` and `Glob` tools read them,
  so no custom tool code is needed.
- It runs headless, for one user, as a CI step or a CLI command. It is not a multi-user chatbot.
- Read-only: allow `Read`, `Grep`, `Glob`; disallow `Bash`, `Write`, `Edit`. The agent proposes and the person decides.

## Constraints (from CLAUDE.md, still in force)

- The agent jar and the CLI jar stay Java 8 with no runtime dependency except relocated Gson.
  **The triage agent must not go into these jars.** Make it a separate, optional module or tool
  (TypeScript with `@anthropic-ai/claude-agent-sdk`, or Python with `claude-agent-sdk`).
- Air-gapped corporate build behind Nexus: the npm or pip package must come from Nexus. Add no other dependency
  without a clear need.
- F-19: never put the text of a `JPasswordField` in a report. Snapshots already give `***` or `""`. The triage
  report must not try to recover the text.
- `runs/` and `record/` of a session belong to the tool. The agent only reads them, and it never runs while a job of the session is in progress.

## Model access (air-gapped)

The SDK starts Claude Code as a subprocess and reads the same environment variables. At work, point it at the
internal gateway, which speaks the Anthropic Messages format, in front of the internal model (DeepSeek):

```bash
export ANTHROPIC_BASE_URL=https://<internal-gateway>
export ANTHROPIC_AUTH_TOKEN=<gateway-key>
export ANTHROPIC_MODEL=<model-id>
export CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1   # no telemetry, error reporting or auto-update
export CLAUDE_CODE_DISABLE_EXPERIMENTAL_BETAS=1     # no Anthropic-only beta headers to a non-Anthropic backend
```

At home, a normal Anthropic API key works for the first spike.

Open points:

- Licensing of the SDK with non-Anthropic models: ask legal before anything beyond internal tooling.
- Tool-calling quality of the internal model: compare with Claude on the same failed runs.

## Sketch (TypeScript, not tested)

```ts
import { query } from "@anthropic-ai/claude-agent-sdk";

for await (const m of query({
  prompt: `Triage the failed scenario in <run folder>. Classify it as
REAL_BUG | FLAKY | GOLDEN_OUTDATED | ENVIRONMENT. List the evidence files and the likely cause.`,
  options: {
    cwd: runFolder,
    allowedTools: ["Read", "Grep", "Glob"],
    disallowedTools: ["Bash", "Write", "Edit"],
    maxTurns: 25,
  },
})) {
  if (m.type === "result") console.log(m.result);
}
```

Check the option names against the SDK version that Nexus serves.

## Questions for the brainstorming

1. Where does it run: as a CLI command (`smoker triage <run>`), a CI step after `run`, or a button in the web UI?
   If it is a web UI button, the server would start one more child process (compare WP-11 rules).
2. Language: TypeScript (Node is already in the build for `smoker-ui`) or Python?
3. Output: Markdown next to `report.html`, JSON for the UI, or both?
4. Test data: which failed runs from the `docs/*-windows-report.md` rounds or from `smoker-demo` make a small
   evaluation set (one case for each class)?
5. Success criterion: for example, the right class in at least 4 of 5 cases, and evidence that a person can check in under 2 minutes.
6. Naming: a new F-number or WP-number in `docs/development-plan.md`, a spec in `docs/superpowers/specs/`.
