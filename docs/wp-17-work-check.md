# WP-17 work round check (procedure for the owner)

This procedure is for you, the owner, on the Windows PC at work (air-gapped network, Nexus, the model gateway).
It checks the triage tool `smoker-triage/` (WP-17) with the internal model through the gateway.
Then you add the section "Work round" to the report `docs/wp-17-triage-experiment-report.md` (design section 7: the work round goes into the same report).

Status of this procedure: not done. Steps 3 to 6 and 8 ran on the Windows PC at home on 2026-12-16 (Windows 11, Node.js v26.13.1, the public API with a Claude login, head 691acf1):
191 tests pass and 1 is skipped. `eval` gave the right class for `c01` (single and agent) and `c05` (agent), each with all quotes verified, and the clone had no changed file.
Not tested before this check: Nexus as the package source, the gateway, the internal model, a real failed run of a company product.
Design: `docs/superpowers/specs/2026-12-13-wp-17-triage-agent-design.md`. Tool README: `smoker-triage/README.md`.

## What the check proves

| Check | What | Where |
|---|---|---|
| J-1 | `npm ci` gets all packages from Nexus, with the Windows program of the SDK. | step 3 |
| J-2 | The build and the tests pass on the work PC. | steps 4 and 5 |
| J-3 | The tool sends to the gateway, not to the public API. | step 7 |
| J-4 | One call through the gateway gives an answer that passes the schema (structured output). | step 8 |
| J-5 | The evaluation of the 8 demo cases through the gateway, both modes, 3 repeats. | step 9 |
| J-6 | `triage` of a real failed run of a company product gives a report that you can check in under 2 minutes for each case. | steps 10 to 12 |
| J-7 | The session folder and the source folder do not change. | steps 10 and 12 |
| J-8 | The result is in the report, with no company text in it. | step 13 |

## Rules

- **The repository is public.** Write no company source, no product name, no class or method name of a company product, no path and no host name into a file of the repository.
  The report gets numbers and short general sentences only. `triage.md` and `triage.json` of a company run stay on the work PC.
- **Company data goes to the gateway only.** Before step 10, step 7 must show the gateway URL. If a line `triage: model endpoint: the public API` shows at any time, press Ctrl+C at once and do not go on.
- The demo cases (`smoker-triage/cases`) are demo data only. They can go through the gateway.
- Use Windows PowerShell 5.1 in your desktop session. Keep one window for all steps: the variables of step 1 exist only in that window.
- Read the UTF-8 files of the tool with `Get-Content -Encoding UTF8`. Without it, PowerShell 5.1 shows `—` as `â€”` (seen at home).
- Put each output folder (`--out`) outside the session folder and outside the source folder. The tool refuses it there (exit code 2).
- If a result differs from the expected result, do not change code. Write the result (without company text) in the report.

## Procedure

1. Set the variables and get the code. Use `master` when PR #75 is merged.
   ```powershell
   $Repo = '<your clone of s.smoker>'
   $Work = 'C:\smoke\wp17'          # output folders; not in a session, not in a source folder
   Set-Location $Repo
   git fetch origin
   git checkout master
   git pull
   git log --oneline -1
   New-Item -ItemType Directory -Force $Work | Out-Null
   ```
   Expected: the log line of the merge of PR #75, or a later commit.

2. Get Node.js v26. After `mvn -B package` the Maven build has its own copy, `smoker-ui\target\node\node.exe` (it comes through Nexus).
   ```powershell
   $env:Path = "$Repo\smoker-ui\target\node;" + $env:Path
   node --version
   npm --version
   ```
   Expected: `v26.13.1` (the version of the tests) and an npm version. If `smoker-ui\target\node` does not exist, run `mvn -B package -DskipTests` in `$Repo` first, or install Node.js v26 from Nexus.

3. Install the packages from Nexus (J-1). Your `.npmrc` (user or project) must name the npm registry of Nexus.
   ```powershell
   Set-Location $Repo\smoker-triage
   npm config get registry
   npm ci
   $LASTEXITCODE
   Get-ChildItem node_modules\@anthropic-ai | Select-Object Name
   ```
   Expected: the registry is the Nexus URL; `npm ci` gives exit code 0; the list has `claude-agent-sdk`, `claude-agent-sdk-win32-x64` and `sdk`.
   At home `npm ci` took 14 s from the public registry. `package-lock.json` names `registry.npmjs.org`; npm normally uses the configured registry in its place. Not tested behind Nexus.
   If a package is missing: the list of the packages that Nexus must serve is in `smoker-triage/README.md`, section "Nexus packages". Write the missing name in the report.

4. Build (J-2).
   ```powershell
   npx tsc -p .
   $LASTEXITCODE
   ```
   Expected: no output and exit code 0. The folder `dist` exists.

5. Run the tests (J-2). They use a fake model call and send nothing.
   ```powershell
   npx vitest run
   ```
   Expected: `Test Files  14 passed (14)` and `Tests  191 passed | 1 skipped (192)`. The skipped test needs POSIX signals.

6. Test the start text.
   ```powershell
   node dist/cli.js triage
   $LASTEXITCODE
   ```
   Expected: `triage: --run is missing`, the usage text, and exit code 2.

7. Set the gateway, and check the endpoint (J-3). Use the values of your gateway. Do not write the token into a file of the repository.
   ```powershell
   $env:ANTHROPIC_BASE_URL = '<gateway URL>'
   $env:ANTHROPIC_AUTH_TOKEN = '<gateway token>'
   $env:ANTHROPIC_MODEL = '<model name of the gateway>'
   Remove-Item Env:ANTHROPIC_API_KEY -ErrorAction SilentlyContinue
   Get-ChildItem Env: | Where-Object { $_.Name -match '^(ANTHROPIC|CLAUDE)' } | ForEach-Object { $_.Name }
   ```
   Expected: `ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN` and `ANTHROPIC_MODEL`, and no other name.
   The whole environment of this window goes to the child process of the SDK. Without `ANTHROPIC_BASE_URL`, the SDK uses a Claude login of the PC or `ANTHROPIC_API_KEY` and sends to the public API.

8. One call through the gateway on one demo case (J-3, J-4).
   ```powershell
   node dist/cli.js eval --mode single --case c01 --repeat 1 --out $Work\first-single
   node dist/cli.js eval --mode agent --case c01 --repeat 1 --out $Work\first-agent
   ```
   Expected, for each command:
   - the first line is `triage: model endpoint: <gateway URL>` (a URL with `user:pass@` shows without that part). If it says `the public API`, stop (rules).
   - `eval: c01 1/1 GOLDEN_OUTDATED`, then the table with `right` `yes`.

   At home on Windows: single 3 of 3 quotes verified in 10 s; agent 3 of 3 in 12 s.
   If the line is `eval: c01 1/1 ERROR`, read the error:
   ```powershell
   Get-Content -Encoding UTF8 $Work\first-single\eval-result-single.json | Select-String '"error"'
   ```
   - `model: error_max_turns`: the structured output did not come back. Write it in the report. The evaluation of step 9 then gives no useful number.
   - a text about the login, the URL or the model name: correct the variables of step 7 and do step 8 again.
   - `answer: ...`: the model answered, but the answer did not pass the schema or the quote check. Write the text in the report, and go on.

9. The evaluation of the 8 demo cases through the gateway (J-5). Each mode is 24 calls. At home each mode took about 5 minutes.
   ```powershell
   node dist/cli.js eval --mode single --repeat 3 --out $Work\eval
   node dist/cli.js eval --mode agent --repeat 3 --out $Work\eval
   Get-Content -Encoding UTF8 $Work\eval\eval-table-single.md, $Work\eval\eval-table-agent.md
   ```
   Expected: a line `eval: <case> <k>/3 <class>` for each call, then two tables. Each table ends with `Right cases: <n> of 8.`
   The success criterion of the home round (design section 7) is: agent 6 or more of 8, no `REAL_BUG` as `GOLDEN_OUTDATED`, 90 % or more verified evidence. The home round gave 8 of 8 in both modes.
   The column `cost (USD)` is the estimate of the SDK. For a model name that the SDK does not know, it can be 0 or wrong.
   These tables hold demo data only. You can copy them into the report.

10. Choose a real failed run and record the start state (J-6, J-7). Take a run of a company product whose cause you know, so that you can judge the report. A `REAL_BUG` and a `GOLDEN_OUTDATED` are the best.
    ```powershell
    $Session = '<the session folder>'
    $Run = "$Session\runs\<run id>"
    $Source = '<the Git checkout of the product at the build of the run>'
    $Since = '<the commit of the last build that passed>'
    function Get-TreeHash($p) { Get-ChildItem -Recurse -File $p | Sort-Object FullName | Get-FileHash -Algorithm SHA256 | ForEach-Object { $_.Hash + ' ' + $_.Path.Substring($p.Length) } }
    $SessionBefore = Get-TreeHash $Session
    git -C $Source status --short
    ```
    Expected: `git status` shows no line (a clean checkout). If it shows lines, `--since` reads changes that are not in the run; write that in the report.

11. Triage the run (J-6). The agent mode is the default.
    ```powershell
    Set-Location $Repo\smoker-triage
    node dist/cli.js triage --run $Run --source $Source --since $Since --out $Work\run1
    $LASTEXITCODE
    ```
    Expected: the first line `triage: model endpoint: <gateway URL>`. Exit code 0 (a report exists) or 1 (no case got a valid answer). The files `$Work\run1\triage.md` and `triage.json`.
    Then open the report, and time your read of each case:
    ```powershell
    Get-Content -Encoding UTF8 $Work\run1\triage.md
    ```
    For each case write down (on paper or on the work PC, not in the repository): the class, if it is right, the seconds for the read, and if each evidence line points to the right file and line.
    You can also run it with `--mode single` and a second `--out` folder, and compare.

12. Check that nothing changed (J-7).
    ```powershell
    Compare-Object $SessionBefore (Get-TreeHash $Session)
    git -C $Source status --short
    Get-ChildItem -Recurse -File $Work\run1 | ForEach-Object { $_.FullName }
    ```
    Expected: `Compare-Object` gives no output; `git status` gives the same lines as in step 10; all files of the tool are below `$Work\run1` (`triage.json`, `triage.md`, `input\.smoker-triage`, `input\changes.log`, `input\changes.diff`, and one `case.md` for each case).

13. Write the report (J-8). Add the section "Work round" to `docs/wp-17-triage-experiment-report.md` at home, from your notes. Put in it:
    - the date, the head commit, the Node.js version, and `npm ci` from Nexus: yes or no (with the missing package names);
    - the model as "the internal model of the gateway" (no name if the name is internal);
    - the two tables of step 9 and the three numbers of the success criterion;
    - for step 11: the number of cases, for each case the expected class, the class of the report, right or not, the seconds for the read, and the evidence verified or not. Use neutral words, for example "case 1 (a changed label)". No source text, no product name, no path;
    - each deviation of this procedure and each error text (without company paths);
    - one sentence: is the tool worth a further step at work, yes or no, and why.

## Clean up

1. Remove the gateway variables of the window:
   ```powershell
   Remove-Item Env:ANTHROPIC_BASE_URL, Env:ANTHROPIC_AUTH_TOKEN, Env:ANTHROPIC_MODEL -ErrorAction SilentlyContinue
   ```
2. The folder `$Work\run1` holds company text (case files, change files, the report). Keep it or delete it by the rules of your company. Do not copy it to a private PC or into the repository.
3. `$Work\first-*` and `$Work\eval` hold demo data only.
