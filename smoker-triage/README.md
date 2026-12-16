# smoker-triage (WP-17, experiment)

A command-line tool that reads one finished s.smoker run and proposes a class for each failed scenario.
It uses the Claude Agent SDK. The agent proposes. The person decides.
The tool is not a module of the Maven build, not in the two jars and not in the Windows workflow.
Design: `docs/superpowers/specs/2026-12-13-wp-17-triage-agent-design.md`.
Plan: `docs/superpowers/plans/2026-12-13-wp-17-triage-agent.md`.

The tool reads the session folder and the source folder. It writes only under `--out` (seen in the home round of 2026-12-14: the case files did not change).
The SDK keeps no session on the disk (`persistSession: false`).
Merged to `master` in PR #75 (commit 40d75e2, 2026-12-16).

## Status

- Built: all code, 8 demo cases, 192 Vitest tests (`npx vitest run`, 14 files; on Windows 191 pass and 1 is skipped).
- Home round 2026-12-14 (`claude-sonnet-5-5`, subscription login): `single` 8 of 8 cases right, `agent` 8 of 8; no `REAL_BUG` as `GOLDEN_OUTDATED`; verified evidence 94.4 % (single) and 93.3 % (agent). Report: `docs/wp-17-triage-experiment-report.md`.
- Windows 11 at home (2026-12-16, head 691acf1, Node.js v26.13.1): `npm ci` from the public registry, the build, 191 tests pass and 1 is skipped (POSIX signals); `eval` with real calls gave the right class for `c01` (single and agent) and `c05` (agent), all quotes verified, no changed file in the clone.
- Not tested: `ANTHROPIC_API_KEY` as the login, the gateway, Nexus. The procedure of the work round: `docs/wp-17-work-check.md`.

## Build and test

Node.js v26.13.1 is the version of `smoker-ui`. The Maven build of `smoker-ui` has a copy in `smoker-ui/target/node`.

```bash
cd smoker-triage
npm ci
npm run build      # tsc to dist/
npm run typecheck  # tsc of src and test (tsconfig.test.json), no output
npm run lint       # Biome, lint rules only (biome.json: the style group is off)
npm test           # Vitest, no model call, no network
```

`.github/workflows/checks.yml` runs `typecheck`, `lint`, `build` and `test` on Ubuntu for each pull request. The Windows workflow does not run them.

## Command `triage`

```bash
node dist/cli.js triage --run <run folder> --source <checkout> --out <folder>
     [--since <ref>] [--mode agent|single] [--model <id>]
     [--max-scenarios 5] [--max-turns 30] [--max-cost 1.00] [--ignore-unfinished]
```

| Option | Meaning |
|---|---|
| `--run` | A run folder with `job-result.json`. Usually `<session>/runs/<id>`. |
| `--source` | The product source (a Git checkout). |
| `--out` | The output folder. It must be outside the session folder and the source folder. |
| `--since` | The last passing commit. The tool writes `git log` and `git diff` of `<ref>..HEAD` to `<out>/input/`. Without it, the tool has the present source only. |
| `--mode` | `agent` (default): the model gets tools to read files. `single`: one answer, no read tool (2 turns: the SDK gives the structured output through a tool call). |
| `--model` | The model id. Else the environment variable `ANTHROPIC_MODEL`. The tool refuses to start without a model name. |
| `--max-scenarios` | At most this number of cases (default 5). The rest goes to `notTriaged` with a reason. |
| `--max-turns` | The turn limit of the agent (default 30). |
| `--max-cost` | The cost limit of each model call in USD (default 1.00). A positive number. The tool gives it to the SDK as `maxBudgetUsd`. |
| `--ignore-unfinished` | Pass a run folder of the session that has `job-progress.json` (a run that was killed). |

Each model call has a time limit of 10 minutes.
Before the first model call, the tool writes one line to the error output:
`triage: model endpoint: <ANTHROPIC_BASE_URL>` (without a `user:password@` part), or `triage: model endpoint: the public API (ANTHROPIC_BASE_URL is not set)`.

Exit codes:

| Code | Meaning |
|---|---|
| 0 | The report exists. |
| 1 | No case got a valid answer. |
| 2 | A wrong argument or a refused start. |

The class of a failure does not change the exit code. The tool is advice, not a gate.
Run with no argument: exit code 2 and the usage text (seen).

The tool refuses to start (exit code 2) when:

- the run folder has no `job-result.json`, or has `job-progress.json`;
- `job-result.json` has not the format of the tool: a list `scenarios` whose entries have the texts `key` and `status` (F-57; `name` is optional, as in a scenario file without a name). An older run of the history can have no list: its line shows dashes;
- another run folder of the session has `job-progress.json` (use `--ignore-unfinished`);
- `record/record.json` exists without `record/record-result.json` (a recording is in progress);
- `--out` is in the session folder or in the source folder;
- the session folder (or the run folder) or the source folder is in `--out` or equal to it: `triage: the session folder and the source folder must be outside --out`;
- `<out>/input` exists without the marker file `.smoker-triage`: `triage: <out>/input exists and was not made by smoker-triage`. Nothing is deleted.

A run folder is in a session when its parent folder is `runs` and the folder above it has `session.json`.
The suite file is the field `suite` of `session.json` (default `suite.json`). Each entry of `scenarios` is relative to the folder of the suite file.

### Output

- `<out>/triage.json` and `<out>/triage.md`. The Markdown file comes from the JSON file.
- `<out>/input/`: `changes.log`, `changes.diff` (with `--since`), and `<case>/case.md` for each case. `case.md` is made from the JSON files of the run with no model. Both modes get the same file.
  The tool writes the marker file `<out>/input/.smoker-triage` when it makes the folder. With the marker, a new triage first deletes `changes.log`, `changes.diff` and each folder that holds a `case.md`,
  so that no file of an earlier triage can verify a quote. It deletes no other file there, and never a folder without the marker.
- Both prompts name the three roots. The single prompt also names the case file as root `input`, file `<case>/case.md`.
- Classes: `REAL_BUG`, `FLAKY`, `GOLDEN_OUTDATED`, `ENVIRONMENT`, `UNCLEAR`. Confidence: `high`, `medium`, `low`.
- Action kinds: `fix`, `rerun`, `approve`, `ignore-field`, `check-environment`, `investigate`.
- Each evidence entry is a quote of 8 characters or more, with its file. The tool searches the file for the quote (equal white space; for a `.json` file also in the decoded strings).
  Found: `verified` true. Else the report marks the entry `not verified`.
  A file that starts with its root name (`input/changes.log`) is also found. The report keeps the file path relative to its root.
- An answer with no verified evidence entry gets no class and no action in `triage.md` and `triage.json`.
  The case has the error `answer: no verified evidence`. `triage.json` keeps the class of the model as `unverifiedClass` and the entries with `verified` false.
  Such a case counts as a case without a valid answer for the exit code.
- The case file shows at most 5 failed steps. The answer must name each of them. The tool drops an answer step that is a real failed step of the scenario but not in the case file.
  The history uses the same steps. The step status in `triage.md` comes from the run, not from the answer.
- A scenario with a failed step gets a case. The entry `(application start)` is a case without a folder. All scenarios with the same `not run:` error make one run case: `run`, then `run-2` and so on.
  Its heading has the case id and the `not run:` text, then a line `Scenarios:` with the scenario keys. A run case in `notTriaged` also names its scenario keys.
  `PASS`, `NO_GOLDEN`, `SKIPPED` and each scenario of a stopped run are not cases.
- The report never states or guesses the text of a password field (F-19).

## Command `eval`

```bash
node dist/cli.js eval [--mode agent|single] [--model <id>] [--case <id>] [--repeat 3] [--cases <folder>] [--out <folder>]
     [--max-cost 1.00]
npm run eval -- --mode single --repeat 3
```

`eval` runs the cases of `cases/` (default) and scores each repeat. Defaults: `--mode agent`, `--repeat 3`, `--out eval-out/`.
It writes `eval-table-<mode>.md` and `eval-result-<mode>.json` under `--out` after each case, and prints the table at the end.
So a part result stays when the evaluation stops. After each repeat it writes one line to the error output: `eval: <case> <k>/<n> <class or ERROR>`.
A refused start of one repeat (exit code 2 of `triage`) is an error repeat of that case; the next repeat runs.
The table has, for each case: the case id, the name of `expected.json`, expected class, class of each repeat, key file named, verified entries of all entries, turns, seconds and cost.
The success criterion is in `docs/development-plan.md` (WP-17).

## The 8 demo cases

`cases/<id>/` has `session/`, `source/`, `input/changes.log`, `input/changes.diff` and `expected.json`. The cases are files in Git.
The case ids are neutral (`c01` to `c08`), the session name is `demo`, and each path of the work folder is `/work/case/...`.
Reason: the model sees the folder names in the paths and in the prompt; a name like `flaky-timeout` tells it the class.
The descriptive name is only in `src/scripts/case-edits.ts` and in the field `name` of `expected.json` (outside the three roots).
`make-cases` and a test refuse a file below `session/`, `source/` or `input/` that holds a case name or a class name; a test checks the prompts too.
The cases hold no absolute path of the machine and no `.png` file (checked with `grep` and `find`).

| Case | Name | Class | How |
|---|---|---|---|
| `c02` | `bug-total` | `REAL_BUG` | The commit "Tidy the table model" makes `demo.total` wrong. History `N P F`. |
| `c05` | `bug-exception` | `REAL_BUG` | The commit "Simplify greet" removes a guard. A stack trace in `demo.log` is the log hit. A later step has `ERROR`. History `N P E`. |
| `c01` | `golden-label` | `GOLDEN_OUTDATED` | The commit "Greet button reads Say hello" changes a `.text`. History `N P F`. |
| `c07` | `golden-new-component` | `GOLDEN_OUTDATED` | The commit "Add the Clear button" gives an `UNEXPECTED` line. History `N P F`. |
| `c08` | `flaky-timeout` | `FLAKY` | One build. A random delay near the time limit of a `WAIT_FOR`. History `N F P P P P F`. |
| `c04` | `flaky-volatile` | `FLAKY` | A session text with a random number. History `N F F F`. |
| `c06` | `env-before` | `ENVIRONMENT` | A `before` command with exit code 1 (the simulator is down). History `N P E`. |
| `c03` | `env-locale` | `ENVIRONMENT` | A JVM with `tr`/`TR` (through `JAVA_TOOL_OPTIONS`) and no locale keys. History `P P F`. |

Each case has 2 or 3 commits that have no relation to the failure.

### Make the cases again

```bash
npm run build && npm run make-cases                       # all cases
node dist/scripts/make-cases.js --case <c01 to c08, or the name> [--out <folder>]
```

`make-cases` needs a JDK 21 (`SMOKER_JDK`, default a Temurin 21 folder), `javac`, `jar`, Git and the built `smoker-cli.jar` and `smoker-agent.jar`.
The demo source stays as it is: the script applies each case edit to a copy and builds that copy.
It runs `run --session` with `--home <work>/home`, so it does not use the machine lock of the user.
The script needs a display. Tested on macOS (Maven on JDK 27 for the jars). Not tested: Windows (the unit tests of its edits pass there, also on a checkout with CRLF line ends).

## Environment

At home (public API, only `smoker-demo` data and source):

```bash
export ANTHROPIC_API_KEY=<key>
node dist/cli.js eval --mode single --model claude-sonnet-5-5 --repeat 3
```

Without `ANTHROPIC_API_KEY` the SDK child uses the Claude Code login of the user (a Claude subscription). The home round of 2026-12-14 used this login. The cost column is then an estimate of the SDK; the subscription charges no money.
Not tested: `ANTHROPIC_API_KEY`.

At work (gateway, same commands):

| Variable | Use |
|---|---|
| `ANTHROPIC_BASE_URL` | The gateway URL. |
| `ANTHROPIC_AUTH_TOKEN` | The token of the gateway. |
| `ANTHROPIC_MODEL` | The model name of the gateway. |

The whole environment of the caller passes to the child process of the SDK, with `ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN` and `ANTHROPIC_API_KEY`.
Without `ANTHROPIC_BASE_URL` the call goes to the public API. The endpoint line before the first call shows which one.
The tool sets `CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1` always.
It sets `CLAUDE_CODE_DISABLE_AUTO_MEMORY=1` always: without it, the auto memory of the user goes into the system prompt also with `settingSources: []`.
It sets `CLAUDE_CODE_DISABLE_EXPERIMENTAL_BETAS=1` when `ANTHROPIC_BASE_URL` is set.
The company source goes to the gateway only. Never use the public API with product source of the company.

## Agent settings (SDK 0.3.346)

Option names as installed. The type file of the SDK shows them. No run with a model has shown them.

- `settingSources: []`. Without it, the SDK loads the user, project and local settings (`CLAUDE.md`, hooks, plugins) of the person who runs the tool.
- `permissionMode: 'dontAsk'`.
- `persistSession: false`. Without it, the SDK writes a transcript with the case text and source to `~/.claude/projects/`.
- Agent mode: `tools: ['Read', 'Grep', 'Glob']`. Single mode: `tools: []`, and `Read`, `Grep` and `Glob` are also disallowed.
- `disallowedTools`: each built-in tool of the SDK except the three read tools (derived from `BUILTIN_TOOL_NAMES`), `Task`, and `mcp__*`.
- `strictMcpConfig: true`. No MCP server starts.
- A `PreToolUse` hook with `onFailure: 'block'` denies each `Read`, `Grep` and `Glob` with a path outside the three roots
  (session folder or run folder, `--source`, `<out>/input`). It checks each path key that is present (`file_path`, `path`, `notebook_path`). It also denies a path that starts with `~`, a drive-relative path (`C:foo`), a link out of a root, and a glob that is absolute or has `..`.
  The hook runs on the machine of the tool: the model cannot change it. Reason: text in logs and source is data, not an instruction.
- `cwd` is `<out>/input`. The session folder and the source folder are `additionalDirectories`.
- `outputFormat: { type: 'json_schema', schema }` and `structured_output`. When the field is absent, the tool takes the last JSON object of the answer text (also in a fenced block). One check for both ways.
- `maxTurns` from `--max-turns`, `maxBudgetUsd` from `--max-cost`. A system prompt of the tool for each mode (a plain string).
- When the SDK throws after a result with an error subtype, the case keeps that first error (for example `model: error_max_turns`).

## Nexus packages

The corporate build is air-gapped behind Nexus. Nexus must serve these npm packages:

- Runtime: `@anthropic-ai/claude-agent-sdk` 0.3.346 (exact version in `package.json`).
- Its platform packages. The SDK installs the native Claude Code program as an optional package for each platform.
  `package-lock.json` lists `@anthropic-ai/claude-agent-sdk-darwin-arm64`, `-darwin-x64`, `-linux-arm64`, `-linux-arm64-musl`, `-linux-x64`, `-linux-x64-musl`, `-win32-arm64` and `-win32-x64`.
  Windows needs `-win32-x64` (or `-win32-arm64`).
- `@anthropic-ai/sdk` and the other packages of `package-lock.json` (208 entries with `resolved`, counted with `grep`).
- Dev: `typescript` 7.0.2, `vitest` 5.1.2, `@types/node` 26.6.6 (the versions of `smoker-ui`), `@biomejs/biome` 2.6.11 and its platform package (for Windows `@biomejs/cli-win32-x64`).

Not tested: Nexus as the package source, `npm ci` behind Nexus. `npm ci` on Windows from the public registry passed (2026-12-16).

## Limits

- No button and no page in the web UI. No Jira call: the issue draft is text in the report. No screenshot as evidence.
- The tool reads no product log outside the three roots. It does not triage a run in the running application as a tested case.
- No `p2.product` case. No path outside ASCII.
- A report is advice. A case without a verified evidence entry gets no class (see Output).
- The system prompt is a first draft. A change after the first evaluation goes into `docs/wp-17-triage-experiment-report.md`. Eight cases are easy to overfit.

Not tested: the gateway and the internal model; structured output through the gateway; Nexus; a product of real size;
a path outside ASCII; a run in the running application; a product log outside the three roots; `ANTHROPIC_API_KEY` as the login (the home round used the subscription login).
