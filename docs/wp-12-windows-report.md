# WP-12 Windows test

Date: 2026-12-02. Commit: `7e9981d` (`master`, PR #44). Procedure: `docs/wp-12-windows-check.md`.

W-1, W-2, W-5 to W-13 passed. W-3, W-4 and W-14 passed through the API of the server; nobody looked at the pages on Windows.
Claude Code did the steps from a Mac through Rex, in the desktop session of the owner. A PowerShell script sent the requests that the pages send
(`GET`, `POST` and `PUT` on `127.0.0.1` with the token and the own `Origin`). So this test checks the server, the files and the application on Windows,
not the pages in a browser on Windows. The pages had their browser checks on macOS (Chromium).

## Environment

- OS: Windows 11 Pro, build 26300. Shell: PowerShell 5.1.26100.10068. Session of the owner (console).
- Build: Maven 3.9.6, JDK 25.0.1 (Eclipse Adoptium), `mvn -B package -DskipTests`: exit code 0. The CLI and `ui` ran on the same JDK.
- JRE 8 of the application: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe`.
- Application: `p2.product` of `p.osgi.ds`. No hardware simulator. Browser: none (see above).
- `ui`: `ui --no-open --port 0 --home D:\dev\s.smoker\local\home --session D:\dev\s.smoker\local\p2-product --agent C:\tools\smoker-agent.jar`.

## Scenario `walk` before the check

| Id | Action | Note |
|---|---|---|
| `s000` | `WAIT_FOR` on `@ChatPanel.textPane`, `text`, `timeoutMs` 30000 | |
| `s001` | `CLICK` on the button `Settings` of `OSGi Chatbot` | locator with `x` and `y` |
| `s002` | `CLICK` on the button `Cancel` of `Settings` | locator with `x` and `y` |

The session had no `lint-baseline.json`.

## Results

| Check | Expected result | Actual result | Result |
|---|---|---|---|
| W-1 | Build passes | Exit code 0. Vitest printed `[ERROR]` lines of tests that log an expected error (`ui: token needed`, 401); they do not fail the build. | Pass |
| W-2 | `ui` lists `p2.product`; a run gives a result | `GET /api/v1/sessions` gave `p2-product`. `POST .../runs` gave run `20261202-192500`: `walk` PASS in 3.5 s. | Pass |
| W-3 | The editor data shows the steps; a changed step | `GET .../edit` gave the three steps, a version of 64 hex characters and `canSave` true. The script changed `timeoutMs` of `s000` to 35000. The page was not looked at. | Pass (API) |
| W-4 | The component list from a golden | `GET .../components?before=` gave `source` `golden`, `step` `s002`, 7 components of the window `OSGi Chatbot` and the windows `OSGi Chatbot` and `🕐 OSGi Clock`. The script added a `CLICK` on `@InputPanel.textArea`. | Pass (API) |
| W-5 | Dry run names the goldens; save writes `walk.json` with a new id | Dry run: `goldenRemoved` `["s000"]`, `ids` `s003`, `walk.json` not changed. Save: `saved` true. `walk.json` had the three changes in the layout of the tool; `ignore`, `windowKeys`, `autoNames`, `maxRows` and the `x`/`y` locators stayed. Undo line `saved the scenario`. The golden file had `s001` and `s002`. | Pass |
| W-6 | The new step runs; the named step gives `No golden` | Run `20261202-192600` (7 s): `s000` and `s003` `NO_GOLDEN`, `s001` and `s002` PASS. Approve state `open` with `s000` and `s003`. | Pass |
| W-7 | Approve writes the golden | `POST .../approve` with `s000` and `s003`: 200, `approved` both, 11 components each, no warning. State `done`. | Pass |
| W-8 | Next run PASS | Run `20261202-192625`: `walk` PASS, the four steps PASS. | Pass |
| W-9 | Baseline equals the file of the CLI | `POST .../names/baseline`: 200, 14 results in the baseline. `lint --session --write-baseline`: exit code 0. The two files have the same SHA-256 (`81CB39ED…`). | Pass |
| W-10 | `Undo` takes the baseline back | 200; `lint-baseline.json` does not exist. A second undo gave 404 `undo: no change to take back`. | Pass |
| W-11 | `Undo` takes the approve back | The undo line was `approved 2 steps`. Undo: 200. The SHA-256 of `walk.golden.json` equals the value before the approve. `s000` and `s003` show no golden again. | Pass |
| W-12 | Approve refused after a Git checkout | Run `20261202-192705`: state `open`. After `git checkout -- scenarios/walk.json`: `git status` had no line for `walk.json`; its time of last change (22:27:15.388) was after `job-result.json` (22:27:11.350). The state became `refused` with `approve: the scenario changed after this run. Run the session again.`; `POST .../approve` gave 409 with the same text. | Pass |
| W-13 | No application JVM at the end | No Java process with `-javaagent:…smoker-agent.jar=config=` and no `ui` process. | Pass |
| W-14 | The step page shows in an acceptable time | The request of the page `s003` took 17 to 30 ms (5 requests, after the approve). The time of the page in a browser was not measured. | Pass (API) |

## Findings

- The procedure (step 6.3) asks to change the name of the step that clicks `Settings`. That step has a locator with `x` and `y`, so the editor gives it no `Edit` (spec, Review Focus 5). The script changed only `s000`. Correct the procedure: use a step without `x` and `y`, or say that such a step can only move.
- `ui` ended before step 16 without a line in its output. Its Rex tab was closed when the script wanted to send Ctrl+C. Each request up to step 15 worked. The cause is not known. No JVM stayed.
- `PUT` on a scenario from Windows PowerShell 5.1 (`ConvertTo-Json`) worked: the server read the body and kept each field.

## Clean up

The session `D:\dev\s.smoker\local\p2-product` is back from the copy of step 3: `walk.json` and `walk.golden.json` have the SHA-256 of the copy.
The undo folder `local\home\undo\p2-product` is deleted. `C:\smoke\wp12` (the copy, the logs) and `C:\tools` stay.

## Not tested

The pages in a browser on Windows (the buttons, the marks `changed` and `new`, the questions, the keyboard), Linux, a remote desktop, a build behind Nexus,
a product with the hardware simulator.
