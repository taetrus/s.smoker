# WP-16 Windows test

Date: 2026-12-06. Commit: `64b9340` (`master`, after PR #49). Procedure: `docs/wp-16-windows-check.md`.

Y-1 to Y-15 passed. No defect of the tool stops a task. The check found two defects of the record page (N-1, N-2) and one usability point of the editor (N-4). The owner had a design question about the order of the panels (N-6). N-1, N-2, N-4 and N-6 are fixed, and the follow-up check of the same day passed (section "Follow-up check").
The owner did the steps on the pages and in the application with real clicks and real keys, on the Windows PC.
Claude Code did steps 1 to 4, the restart of `ui` (step 12), the end of `ui` and the clean-up through Rex. It read the files, the hashes and the processes through Rex after each step.
The owner opened the record page early (Part 2 of the session): the audit fixes 9285b7d and 171be0f had no code review, and 171be0f loads the record page as a separate file.

## Environment

- OS: Windows 11 Pro, build 26300. Shell: PowerShell 5.1.26100.10068. Session of the owner (console).
- Build: Maven 3.9.6, JDK 25.0.1 (Eclipse Adoptium), `mvn -B -q package -DskipTests`: exit code 0. The CLI and `ui` ran on the same JDK.
- JRE 8 of the application: 1.8.0_341 (`javaVersion` of `job-result.json`). Locale `en-US`, time zone `Asia/Istanbul`, Metal look and feel.
- Application: `p2.product` of `p.osgi.ds`. No hardware simulator.
- Browser: Google Chrome 158.0.8127.108 (64-bit). Display scale 100 %.
- One monitor (the check ran at home). The procedure expects two monitors, with the application always on top on the first one.
- `ui`: `ui --home D:\dev\s.smoker\local\home --session D:\dev\s.smoker\local\p2-product --agent C:\tools\smoker-agent.jar`, address `http://127.0.0.1:8765/`. After the restart: `--port 0`, port 58263.
- Before the check, the session had the scenario `walk`, and `settings.json` did not exist. The owner had made a scenario `HHH` with a try of the record page before the check.

## Results

| Check | Expected result | Actual result | Result |
|---|---|---|---|
| Y-1 | Build passes on JDK 17 or later | Maven 3.9.6 on JDK 25.0.1: exit code 0. Vitest printed `[ERROR]` lines of tests that log an expected error; they do not fail the build. | Pass |
| Y-2 | `ui` starts; top bar and workplace in Chrome | `ui: http://127.0.0.1:8765/?token=…`. Top bar with `s.smoker`, the session menu, the theme switch and `Run`; the workplace with three panels. The page was dark (the default without `settings.json`); Windows was in light mode. | Pass |
| Y-3 | One click from the workplace shows the difference | One click on the `Needs action` row of `wp16-check` opened step s001. Panel 3 showed `EXPECTED -` (golden) and `ACTUAL +` (run) for `@ChatPanel.textPane` `text`. | Pass |
| Y-4 | `Run` starts a run; live workbench | The top bar showed the running state and `Stop run`. The live workbench showed the scenarios and the steps change during the run. | Pass |
| Y-5 | At the end, the first failed step; `Next failure` | The run (`20261206-070621`) gave FAIL for `HHH`, `walk` and `wp16-check` (see N-7). `Next failure` moved to the next failed step and was disabled after the last one; it does not go back to the first one (N-5). | Pass |
| Y-6 | Approve and take back in the run workbench | `Approve this step` on `wp16-check` s001, the question, `Approved.` and the undo line. `Undo`: `Approve this step` came back and `Approved.` went. The hash of `wp16-check.golden.json` after the undo equals the hash before the approve (`1275B986…7B25679`). | Pass |
| Y-7 | Edit a step, save, stay in the scenario workbench | First try: the owner changed the step name (`= "wp16b"`), not the value; the save gave no question, correctly, and the golden did not change (N-4). Second try: `Value` `wp16b`, `Apply`, `Save`: the question `Save? The goldens of s002 will be removed. The next run gives No golden for them.`, then `Saved. Run the session and approve the changed steps.` The page went from `/edit` to the scenario view (`/sessions/p2-product/scenarios/wp16-check`). `Move up`, `Move down` and `Delete` show when a step is selected. | Pass |
| Y-8 | Record and save; one state line and one message line | The record page showed at once (not blank), first `Paused wp16-check`. `Record`: a click on `@InputPanel.clearButton` and the text `wp16` gave `CLICK` and `SET_TEXT`; the preview showed `BEFORE - ""` and `AFTER + "wp16"`. One state line (`Recording wp16-check Not saved`), no other message line. `Save` wrote `wp16-check.json` (2 steps), the golden file and the lint file, but no `Saved.` showed (N-2). `End recording`: `The recording ended.`, the application closed, `record-result.json` `"exit": 0`, `"stopRequested": true`, `"forced": false`. | Pass |
| Y-9 | The theme switch changes the theme at once | `System`, `Dark`, `Light`: the page changed at once, without a reload. | Pass |
| Y-10 | A reload keeps the theme | `settings.json` `{"theme": "light"}`. F5: the light theme at once, no flash of the dark theme. | Pass |
| Y-11 | A restart on another port keeps the theme | Restart with `--port 0`: port 58263, light theme. | Pass |
| Y-12 | `System` follows Windows | `System`, then the Windows mode changed to dark and back: the page followed by itself, without a reload. | Pass |
| Y-13 | Narrow window; menu; about 1024 px | About 480 px: no horizontal scroll, one `Menu` button with the five items. Escape closed the menu, and the button had the focus ring. About 960 px: the steps and the detail at the top, the run panel below them with the verdict, the scenarios and `Run details`. | Pass |
| Y-14 | The owner says whether the look is generic | "It doesn't look generic at all." The owner asks whether the `Scenarios` panel (scenario page) and the `Runs` panel (workplace) should be at the top (N-6). | Pass |
| Y-15 | No application JVM and no `record --session` at the end | After the end of `ui`: no Java process on the PC. | Pass |

## Findings

- N-1 (step 10, record page, P2): the record page does not show that it is the record page. Its heading `Recording <name>` is for screen readers only, and the top bar marks `Scenarios`. The owner asks for a visible title. Fixed in PR #52; the follow-up check passed.
- N-2 (step 10.5, record page, P2): `Save` showed no `Saved.`, but the server wrote the three files. The owner clicked `Save` two times, so the undo store has two copies. Fixed in PR #52; the follow-up check passed.
- N-3 (step 10.3): a click into the text area and a click on the chat area gave no step. This is the behaviour of the recorder: a click into a text field moves the focus only (the text gives `SET_TEXT`), and a click on a component that does nothing gives no step. Not a defect.
- N-4 (step 9.3, editor, P3): the step name of a recorded step reads like its action (`SET_TEXT #@InputPanel.textArea = "wp16"`), so the owner changed the name in place of the value. Fixed in PR #52; the follow-up check passed.
- N-5 (step 7.4): `Next failure` stops at the last failed step and does not go back to the first one (`K` goes back). As designed; the procedure now says so.
- N-6 (step 15, design question): the owner asks whether the `Scenarios` panel of the scenario page and the `Runs` panel of the workplace should be at the top left, where navigation starts. The owner is not sure. Decided on 2026-12-06: between 760 px and 1099 px the `Scenarios` panel is now the first row of the scenario workbench and of the run workbench (from 1100 px it was already the left column). The `Runs` panel of the workplace stays: the workplace starts at `Needs action` (top left), and the top bar has the tab `Runs`. Checked on Windows in the follow-up check (pass).
- N-7 (step 5): all three scenarios gave FAIL from the application, not from the tool: the chat text had `Connected! Loaded 408 tool-capable models.` (the model list loaded after the recording), and the model field of `Settings` had `minimax/minimax-m3.1-flash:free` where the golden has `""`. The check used these failures; it did not change a golden file.
- Procedure: step 1 now uses `master`; step 9 says that `Move up`, `Move down` and `Delete` show when a step is selected and that `Save` ends the edit mode; step 10 names the state line; step 5 says that real failures can replace the change of a golden.

## Follow-up check (2026-12-06)

Commit 207e71e (`master`, with PR #52 for N-1, N-2 and N-4 and PR #53 for N-6). The procedure is the section "Follow-up check" of `docs/wp-16-windows-check.md`.
Claude Code did the build, the backup of the session, the start and the end of `ui`, and the clean-up through Rex. The owner did steps 1 to 5 with real clicks and real keys in Chrome on the PC. The environment is the same as above (one monitor).

- Build: `mvn -B -q package -DskipTests` failed one time in the Vitest test `RunWorkbench.test.tsx > two hundred steps render and the selected one is in view` (the heading did not show within the default 1 s of `findByRole`). The test file alone passed 3 of 3 times, and the second build passed. The test now waits up to 10 s (PR #54). The product code did not change.

| Check | Expected | Actual | Result |
|---|---|---|---|
| N-1 | The state line starts with the visible title `Recording` and the name `wp16-follow` | As expected (owner) | Pass |
| N-2 | After one `Save`: `Saved` beside `Save` and `Saved.` in the message line; after 10 s `Not saved` does not come back | As expected (owner). The server wrote `wp16-follow.json` (2 steps: `CLICK` on `@InputPanel.clearButton`, `SET_TEXT` `hello` on `@InputPanel.textArea`), the golden file and the lint file. `record-result.json`: `"exit": 0`, `"stopRequested": true`, `"forced": false` | Pass |
| N-4 | The step form shows `Action` and `Value` first, then `Step name` with its hint and `Group` | As expected (owner) | Pass |
| N-6 | At about 1000 px the `Scenarios` panel is the first row of the scenario workbench and of the run workbench | As expected (owner); the owner accepts the order | Pass |
| End | No Java process after the end of `ui` | No `java.exe` | Pass |

Clean-up: the session folder came back from the copy of the check (only `walk`, no `record` folder), and the undo folder of the session is deleted. The check did not make a run folder.

## Not tested

- Two monitors and the application always on top (the check ran on one monitor).
- A display scale of 125 %.
- Linux, a browser other than Chrome, a screen reader, a touch screen.
- The hardware simulator.
- The approve of all steps of a scenario, and the record page on a page reload during a recording.
