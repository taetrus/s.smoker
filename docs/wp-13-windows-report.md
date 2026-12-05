# WP-13 Windows test

Date: 2026-12-05. Commit: `deaee28` (`master`, after PR #46 and PR #47). Procedure: `docs/wp-13-windows-check.md`.

X-1 to X-20 passed. No new defect of the tool. The FAIL steps of the runs come from input that the recorder correctly did not record (see Findings).
The owner did the steps on the pages and in the application with real clicks and real keys, on the Windows PC.
Claude Code did steps 1 to 4, the restart of `ui` (step 13) and the end of `ui` (step 17) through Rex, and read the files and the processes through Rex after each step.

## Environment

- OS: Windows 11 Pro, build 26300. Shell: PowerShell 5.1.26100.10068. Session of the owner (console).
- Build: Maven 3.9.6, JDK 25.0.1 (Eclipse Adoptium), `mvn -B -q package -DskipTests`: exit code 0. The CLI and `ui` ran on the same JDK.
- JRE 8 of the application: `C:\Program Files\Java\jdk1.8.0_341\bin\java.exe` (1.8.0_341).
- Application: `p2.product` of `p.osgi.ds`. No hardware simulator.
- Browser: the default browser of the owner (`ChromeHTML`, Google Chrome; the version was not written down). Two monitors (from the procedure; not written down by the owner).
- `ui`: `ui --home D:\dev\s.smoker\local\home --session D:\dev\s.smoker\local\p2-product --agent C:\tools\smoker-agent.jar`, address `http://127.0.0.1:8765/`.
- The suite of the session has `"scenarios": ["scenarios"]` and no `before` or `after` command. `record\` did not exist before the check.

## Results

| Check | Expected result | Actual result | Result |
|---|---|---|---|
| X-1 | Build passes | Exit code 0. Vitest printed `[ERROR]` lines of tests that log an expected error (`run: result.json is not readable`); they do not fail the build. | Pass |
| X-2 | Folder entry in `scenarios` | `"scenarios": ["scenarios"]`. No change. | Pass |
| X-3 | Name error; record page; `The application starts…`, then `Paused` | `wp13 check` gave the name error. `wp13-check` opened the record page; the start was fast (owner). The agent wrote `phase` `ready` 0.3 s after the start of `record.json`. | Pass |
| X-4 | No window of the tool in the application | No toolbar and no other window of the tool. | Pass |
| X-5 | Real clicks give steps with goldens | `Settings`, `Cancel`, two times: four `CLICK` steps, each `golden` `ok`. Each step showed in less than 1 s. The mark `snapshot pending…` was too short to see. | Pass |
| X-6 | Text field, then a click in the browser | `wp13` in `@InputPanel.textArea`, then `Pause` on the page: `SET_TEXT "wp13"` at once. `Record`, `more`, a click in the main window: `SET_TEXT "wp13more"`. The application does not check the field when it loses the focus. A `KEY "V"` step (Ctrl+V, `modifiers` 128) came before them. | Pass |
| X-7 | Pick: text on the page, red border only | The page showed the names of the components. The application showed the red border; the second click on `Pick` removed it. | Pass |
| X-8 | `Wait for…`: no-name status, form, regex error, `WAIT_FOR` | Status texts: `needs a name: [OSGi Chatbot] JPanel[2] (give it a name with setName)`, the same for `JTextField` and `MetalComboBoxButton`. The form opened for `@ChatPanel.textPane`. `(` gave the error. The default added `WAIT_FOR` (s008); the step before it got `beforeWait`. | Pass |
| X-9 | Modal dialog `Settings` open | `Rename` to `renamed during dialog` operated. `Pick` showed the dialog. `Wait for…` opened the form for a component of the dialog; `Cancel` gave `Wait for: cancelled`. No `The application did not answer.` and no other step. | Pass |
| X-10 | `Rename`, `Group…`, `Up`, `Down`, `Delete`, preview | Group `Settings` above s002. `Up` and `Down` moved s003 and back; `Down` was not available on the last step. The move removed the goldens of s002 and s003 (`no golden: run and approve`; README, "Recorder toolbar"), so `Changes of s002` showed `no golden: run and approve`. `Delete` removed s008 and s007. | Pass |
| X-11 | `Save` writes three files | `Saved. 6 steps, 4 goldens.` `wp13-check.json` (1870 bytes, 6 steps, `group` on s002), `wp13-check.golden.json` (4960 bytes), `wp13-check.lint.json`. | Pass |
| X-12 | Restart of `ui` during the recording | Ctrl+C ended only `ui`; the application (PID 29008) and `record --session` (PID 43116) stayed (F-31). The new `ui` had the same port and a new token. The line `A recording is in progress` and `Open recording` showed; the page had `after restart` and `Not saved`. A rename back operated. | Pass |
| X-13 | `End recording` stops the application | `Changes are not saved.`, then `End without save`: `The recording ended.` in about 10 s. No force. `record-result.json`: `"stopRequested": true`, `"forced": false`. The stop used stage 2 (`stopping the OSGi framework`, then `System.exit(0)`). No application JVM stayed. | Pass |
| X-14 | First run gives no ERROR | Run `20261205-132324`: `wp13-check` FAIL, no ERROR. startup, s001, s004, s006 PASS; s002, s003 NO_GOLDEN (the move); s005 FAIL: the replay of Ctrl+V pasted the clipboard of the run (`expected="wp13"`). The new JVM (`wp13-check.shared`) gave the same. `walk` PASS. | Pass |
| X-15 | `Undo` takes the save back | The scenario had two saves (step 11 and step 15). The undo put back the bytes of the first save: `wp13-check.json` 1870 bytes with 6 steps, `wp13-check.golden.json` 4960 bytes. The page showed `The change was taken back.` The lint file of the second save stayed. | Pass |
| X-16 | No process at the end | After Ctrl+C on `ui`, no Java process on the PC. | Pass |
| X-17 | Text typed while paused gives no step | `paused` typed while paused, then `Record` and `Pause`: no `SET_TEXT` step with `paused`. | Pass |
| X-18 | Long text: `…`, `[\s\S]*`, the step passes its wait | The owner pasted 26126 characters into the chat input and sent them. The form of `@ChatPanel.textPane`: the value was cut (`cut` `["text"]`) and ended with `…`. The `WAIT_FOR` (s010) has a regex of 2087 characters that ends with `[\s\S]*`. In the second run the wait matched at once (no time-out message). The step gave FAIL on its golden: the owner sent the text two times, and the first send was while the recorder was paused. | Pass |
| X-19 | No `control: cannot write` and no `control: cannot read` | First recording: no line. Second recording: two lines, both from the text that the owner pasted into the chat; the application wrote it to its console. No line of the agent. | Pass |
| X-20 | A second recording deletes the files of the first | `Record more steps`: `record.json` had a new `id` (`20261205-132649`, `newScenario` false). No `record-result.json` and no `saved.json` of the first recording. No error 500. | Pass |

## Findings

- The second run (`wp13-check` FAIL at s008 and s010) is not a defect of the tool. The log of the application (`record\app-output.log`) has `Sending chat message (history size=1)` at 16:31:14.655,
  before the line `[smoker] recording`, and `Sending chat message (history size=2)` at 16:31:29.374, at the click of s009. So the owner sent the text one time while the recorder was paused, then clicked `Record`, pasted again (`KEY "V"`) and clicked `Send`.
  The recorder took the golden of s008 (`SET_TEXT`) at the press on `Send`, before the click acted (`golden` `ok` before s009 showed); it shows the first message, which no step makes. The run sends the text one time only.
  An analysis during the check first named this "F-35: the golden of a `SET_TEXT` step that a click ends shows the effect of the click". The events and the log disprove it. `RecorderWindowTest.goldenOfATextStepDoesNotShowTheNextClick` covers this order (F-21).
- The replay of Ctrl+V (`KEY "V"` with `modifiers` 128) pastes the clipboard of the run, not the text of the recording.
  The owner has no other way to put more than 2000 characters into the field. The `SET_TEXT` step after it sets the text of the recording.
- A stop of the application took about 10 s two times (stage 2, no force). The WP-05 check on `p2.product` measured 2 s. The cause is not known.
- Procedure: step 15.4 does not say that `Record more steps` asks a question that the user confirms with `Start recording`.
  The word `Paused` is a small label beside `Record`; the owner did not see it. Step 16 assumes one save; with two saves the undo puts back the first save.
  Step 9.6 does not say how to send the text once. The instructions of this check named `Send` or Enter, and the owner sent the text two times.
  Corrected in `docs/wp-13-windows-check.md`.
- Order of the check: X-18 moved from step 9 to the second recording of step 15. The chat history of the first recording had a message that was sent while the recorder was paused, so no run can make it again.

## Clean up

The files of the check (`record\`, `runs\`, the three scenario files) are in `C:\smoke\wp13\evidence` (327 files).
The session `D:\dev\s.smoker\local\p2-product` is back from the copy of step 3: `walk.json` has the SHA-256 of the copy. The undo folder `local\home\undo\p2-product` is deleted.
`C:\smoke\wp13` (the copy, the evidence) and `C:\tools` stay.

## Not tested

Linux, a browser other than Chrome, a remote desktop, one monitor, a product with the hardware simulator, a screen reader,
the select mode of `Wait for…` on a window that is always on top while the recorder is paused, a pick with the keyboard.
