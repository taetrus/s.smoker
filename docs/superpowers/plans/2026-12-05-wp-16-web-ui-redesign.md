# WP-16 Web UI Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The web UI gets one design system (direction Developer Console) with a dark and a light theme, a session workplace, a run workbench and a scenario workbench with three panels that stay, and a record page with one state line. The functions of WP-10 to WP-13 stay.

**Architecture:** One frame (`Shell`) holds the top bar, the theme switch, the run control and the one event stream of a run. The routes `runs/:runId` and `scenarios` become layout routes: panels 1 and 2 come from the layout loader, panel 3 is the child route. The server adds three read-only fields to the run data, reads each result file one time for each request, and keeps the theme in `<home>/settings.json`, which it writes into the page as `data-theme`.

**Tech Stack:** React 19, React Router 8 (data router), TypeScript 7, Vite 8, Vitest 5 with Testing Library, plain CSS with variables. New npm packages: `@fontsource-variable/onest` 5.3.1 and `@fontsource-variable/azeret-mono` 5.3.0 (OFL-1.1). Server: Java 8 source level, JUnit 4, relocated Gson (`smoker.core.io.Json`), JDK `com.sun.net.httpserver`.

**Spec:** `docs/superpowers/specs/2026-12-05-wp-16-web-ui-redesign-design.md`. Visual reference: `docs/superpowers/specs/2026-12-05-wp-16-web-ui-mockup.html`. Direction contract: `.impeccable/surfaces/smoker-ui-src-main-frontend.md`. The spec wins where this plan and the spec differ.

## Global Constraints

- Scope: look, layout and flows. No function, API field or server rule of WP-10 to WP-13 changes, except Tasks 1 and 2. `report.html` does not change. `SelfTestIT` needs no change of its assertions.
- CSP `default-src 'self'; frame-ancestors 'none'`: no font from a CDN, no `data:` URI (`build.assetsInlineLimit: 0`), no inline `<style>`, no inline `<script>`, no `style=` attribute in `index.html`. A font is a hashed `woff2` file in `/assets/`.
- `<div id="root">`, the SPA fallback, the output folder `smoker/ui/static` and the tag `<html lang="en">` of `index.html` stay (Task 2 matches that exact tag).
- Plain CSS with variables. No CSS framework, no UI component library, no chart library. No new npm package other than the two font packages.
- Colour values, the type scale, the sizes and the status marks are those of spec section 5, verbatim (copied in "Names and shapes" below). Colour shows state only. No shadow on a panel, no card, no gradient.
- Quality rules of the WP-10 design, section 8, rules 1 to 7 and 9: text contrast 4.5:1, marks, focus and field borders 3:1, in both themes; a link is `a`, an action is `button`, a list is `ul` or `ol`; each control reachable with the keyboard, focus ring 2 px in `--accent`; one set of SVG icons in `Icon.tsx`, no text character as an icon (the mockup uses `▾`, `↑` and `↓`: the product uses SVG icons); correct from 480 px, no horizontal scroll; each control has the states default, pointer over, focus, not available; motion 150 to 200 ms and none with `prefers-reduced-motion`.
- A status never shows by colour only: each mark has a shape, and its text is in the row or is the accessible name of the mark.
- Each rule of spec section 16 stays true. A task that rebuilds a view keeps a test for each rule of section 16 that the view carries.
- No password on a page (`Names.tsx:16-27,135` stays as it is).
- Java 8 source level: no `var`, `List.of`, `String.isBlank`, `Files.readString`. JSON only through `smoker.core.io.Json`. `Locale.ROOT` for each case conversion. New server texts are ASCII.
- Each UI task: read `reference/craft-floor.md` of the skill `impeccable:impeccable` before the first UI edit. Lift markup and CSS from the mockup where it fits. Before the task is complete, run `impeccable detect --json` on the changed TypeScript and CSS files (without tests): the result is `[]`.
- New texts are in Simplified Technical English. The texts of today stay unless this plan names a change.
- Text rule (spec section 13): a task that rebuilds a view removes each hint and status sentence of that view that says what the user sees already. A text for an empty state, for a control that is not available, or for a button that writes stays. The commit message lists each text that the task removed.
- Documents: when a task changes what a user sees or what the API gives, it updates `README.md` in the same commit. State only facts that a build, a test or a run showed; mark each other fact "not tested".
- Branch `wp-16-ui-redesign`. Commit messages start with `WP-16:` and name the requirement (R-67 to R-72). Never `git add -A`. The repository config sets the noreply author address; do not change it. No push without the OK of the owner.
- One Maven build at a time, in the foreground only, with the prefix `caffeinate -d` on macOS. Do not type into the demo windows while the integration tests run. Never write a `while pgrep -f` loop.
- Focused Java run: `mvn -B -pl smoker-cli -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`. Focused UI run: `npm test -- <file>` in `smoker-ui/src/main/frontend`. UI build (type check, Vitest, Vite): `npm run build` in the same folder. Each task leaves `npm run build` green.

## Review Focus

1. A scenario key with a blank and a non-ASCII character (`orders create ü`) and a step id in the address: the selection, `Next failure`, the links of each panel and the history strip use `paths.*`, which encodes each part one time (Task 6, test `aKeyWithABlankAndANonAsciiCharacterIsSelected`).
2. A run with 50 scenarios and a scenario with 200 steps: each panel scrolls alone, the window does not scroll at 1280 px, and the selected row is in view after a load and after `Next failure` (Task 4, test `theSelectedRowScrollsIntoView`; Task 6, test `twoHundredStepsRenderAndTheSelectedOneIsInView`).
3. The scenario file changed after the run, or during a run in progress: a step without `action` shows its id only; `doneSteps` greater than the count of steps in the file gives no error and no negative count (Task 6 `aStepWithoutAnActionShowsItsIdOnly`; Task 7 `moreDoneStepsThanTheFileHasGivesNoError`).
4. The stream of the run drops while the top bar shows `Running…`: the control does not go back to an enabled `Run`; it shows the stale state of today. A `POST .../runs` that answers 409 shows the reason in place and starts no navigation (Task 7 `aStreamThatDropsKeepsTheRunControlInProgress`, `aRefusedStartShowsItsReason`).
5. `settings.json` is damaged, or the home folder is read-only: `GET` gives `system`, the page has no `data-theme`, a `PUT` gives 500, and the switch keeps the theme for the page and shows `The theme was not saved.` (Task 2 `aDamagedFileIsSystem`, `aWriteErrorGives500`; Task 3 `aFailedSaveKeepsTheThemeAndSaysSo`).

## Names and shapes that more than one task uses

### Tokens (`styles/tokens.css`)

| Variable | Dark (`:root`) | Light (`[data-theme=light]`, and `@media (prefers-color-scheme: light)` for `:root:not([data-theme])`) |
|---|---|---|
| `--bg` | `#1b1d21` | `#f2f3f1` |
| `--raised` | `#22252a` | `#fafaf9` |
| `--sel` | `#262a30` | `#e4e7ea` |
| `--seam` | `#2e3238` | `#d0d4d7` |
| `--border` | `#717882` | `#7d848c` |
| `--ink` | `#e6e8eb` | `#1b1d21` |
| `--ink-2` | `#9aa1ab` | `#565d66` |
| `--fail` | `#f2777a` | `#b3262b` |
| `--warn` | `#ffcc66` | `#855400` |
| `--pass` | `#99cc99` | `#2a6e3f` |
| `--accent` | `#6699cc` | `#245a9c` |
| `--on-accent` | `#14161a` | `#ffffff` |

`color-scheme` is `dark` or `light` with the set. Fonts: `--font: "Onest Variable", system-ui, sans-serif`; `--font-mono: "Azeret Mono Variable", ui-monospace, monospace`. Sizes in rem: `--fs-label: .6875rem`, `--fs-mono: .75rem`, `--fs-2: .8125rem`, `--fs-body: .84375rem`, `--fs-title: 1rem`, `--fs-verdict: 1.375rem`. Space: 4, 8, 12, 16, 20 px. Radius 4 px on buttons, fields and menus only. Heights: top bar 44 px, panel head 36 px, row 32 px (scenario row 34 px), button and field 30 px, small button 24 px.

### Status values and marks (`components/Status.tsx`, `components/StatusMark.tsx`)

`StatusValue` gets one new member, `'NOT_RUN'`. Texts: `PASS` `Passed`, `FAIL` `Failed`, `ERROR` `Error`, `HANG` `Hang`, `NO_GOLDEN` `No golden`, `NO_RESULT` `No result`, `NONE` and `NO_RUN` as today, `NOT_RUN` `Not run` (new), `RUNNING` `Running`, `WAITING` `Waiting`, `STOPPED` `Stopped`.

| Values | Shape (`data-mark`) | Colour |
|---|---|---|
| `PASS` | `dot` (8 px) | `--pass` |
| `FAIL`, `ERROR`, `HANG` | `cross` (12 px square with a cross) | `--fail` |
| `NO_GOLDEN` | `triangle` (12 px) | `--warn` |
| `NO_RESULT`, `NONE`, `NO_RUN`, `NOT_RUN`, `WAITING` | `ring` (8 px) | `--ink-2` |
| `RUNNING` | `ring` with the class `pulse` (1.2 s) | `--accent` |
| `STOPPED` | `square` (12 px outline) | `--ink-2` |

`isFailing(value)` stays true for `FAIL`, `ERROR`, `HANG` only.

### API shapes (Tasks 1 and 2; `types.ts`)

```ts
export type RunStepEntry = { id: string; name?: string; group?: string; action?: string; status: Status; durationMs: number; differences: number; logHits: number; needsApprove: boolean }
// RunDetail.scenarios[n] gets: stepList: RunStepEntry[]; approve: ApproveState; notRun?: boolean   (steps stays a number)
// RunScenario gets: notRun?: boolean; RunScenario.steps[n] gets: action?: string
export type Theme = 'system' | 'dark' | 'light'
export type Settings = { theme: Theme }
```

`GET /api/v1/settings` gives `Settings`. `PUT /api/v1/settings` with `Settings` gives 200 and `Settings`; another value gives 400 `{"error":"settings: the theme must be system, dark or light","field":"theme"}`; a write error gives 500.

### New texts (exact)

| Where | Text |
|---|---|
| Top bar navigation | `Workplace`, `Scenarios`, `Runs`, `Names`, `Settings`; session menu entry `All sessions` |
| Theme switch | group `Theme`; options `System`, `Dark`, `Light`; failure `The theme was not saved.` |
| Run control | `Run`; `Running… <done>/<total>`; `Stop run` and its question of today |
| Workplace | `Needs action`; `Approve 1 step` / `Approve <n> steps`; `1 scenario has no golden` / `<n> scenarios have no golden`; `1 new name` / `<n> new names`; `A run is in progress.`; `Nothing to do.`; `No run yet. Start a run.`; `Last run`; `Runs`; `All runs`; `Run from a terminal` |
| Verdict (first match) | `<n> failed` (fail colour); `Stopped`; `No result`; `<n> no golden` (warn colour); `Passed` |
| Verdict, second line | the other counts in the order `<n> no golden`, `<n> passed`, `<n> not run`, then the duration, joined with ` · `; a count of 0 does not show |
| Run workbench | `Next failure`; `Run details`; `Not run`; `second try in a new JVM`; `Back to the steps` |
| Scenario workbench | `Scenario settings` (tab); `Record a scenario, or put a scenario file into the folder.` |
| Record page | `Saved. <n> steps, <m> goldens.` (singular `1 step`, `1 golden`) |

### Addresses

All addresses of today stay (`lib/paths.ts` does not change). `/sessions/:id/runs/:runId` goes to the first target with `replace`; `/sessions/:id/scenarios` goes to the first scenario with `replace`.

---

### Task 1: Run data: `stepList`, `approve`, `notRun`, `action`, one read for each file (R-68)

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionData.java` (`RunDetail.Scenario` 92-103, `RunScenario` 106-127, `run` 309-355, `runScenario` 357-385, `runStep` 388-417, `actionOf` 877-885, readers 936-966), `SessionApprove.java` (`state` 55, `stepState` 66, `newState` 77, `load` 205-253, `locate` 269-285), `SuiteRunner.java:42,287`
- Modify: `smoker-ui/src/main/frontend/src/types.ts`, `src/test-utils.tsx` (`runDetail`, `runScenarioRow`)
- Test: `SessionDataRunsTest.java`, `SessionApproveTest.java`, `UiApiTest.java`
- Docs: `README.md` (the run requests in "Web UI"), `docs/architecture.md` section 3c

**Interfaces:**
- Produces (Java): `static final String SuiteRunner.NOT_RUN = "not run: " + STOP_REASON` (used at line 287 and by `SessionData`).
  `static final class SessionData.Reads` with `RunResult runResult(Path runFolder, String dir)`, `JobResult job(Path runFolder)`, `Scenario scenario(Path file)` (each gives the value of the first read for the same path) and `int mostReadsOfOneFile()` (for the tests).
  New overloads with a last parameter `Reads reads`: `SessionData.run`, `runScenario`, `runStep`; `SessionApprove.state`, `stepState`, `newState`. The present signatures stay and call the overload with `new Reads()`.
  `RunDetail.Scenario` gets `List<RunScenario.Step> stepList`, `SessionApprove.State approve`, `Boolean notRun`. `RunScenario` gets `Boolean notRun`. `RunScenario.Step` gets `String action`.
- Produces (TypeScript): the types of "API shapes". `runDetail()` of `test-utils.tsx` fills `stepList: []` and `approve: { state: 'none' }` by default.

- [ ] **Step 1: Write the failing tests** in `SessionDataRunsTest` (helpers `runFolder`, `job`, `scenario`, `runResult`, `step` exist):

```java
@Test public void runGivesTheStepListOfEachScenario()   // run r1, scenario x with s001 PASS and s002 FAIL (1 difference)
// o.scenarios.get(0).steps == 2 (the count stays); stepList.size() == 2; stepList.get(1).id "s002", status FAIL, differences 1
@Test public void theStepListHasTheActionOfThePresentScenarioFile()   // suiteWithScenario(...) with s001 CLICK #a.b
// stepList.get(0).action equals the text of SessionData.runStep(...).action for s001; a step id that the file does not have: action == null
@Test public void runGivesTheApproveStateOfEachScenario()   // equals SessionApprove.state(session, "r1", "x", running(false)).state
@Test public void aScenarioThatDidNotRunHasNotRun()   // job scenario with status ERROR and error SuiteRunner.NOT_RUN
// run(...).scenarios.get(0).notRun == Boolean.TRUE; runScenario(...).notRun == Boolean.TRUE; another ERROR text: notRun == null
@Test public void aRunRequestReadsEachFileOneTime()   // 3 scenarios, 2 newer runs
// Reads reads = new Reads(); SessionData.run(session, "r1", running(false), reads); assertEquals(1, reads.mostReadsOfOneFile());
@Test public void aStepRequestReadsEachFileOneTime()   // the same with SessionData.runStep(..., reads)
```

In `UiApiTest`: `theRunHasTheStepListAndTheCountOfSteps` (`steps` is a JSON number, `stepList` is an array, `approve.state` is a text; no `notRun` member for a scenario that ran).

- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest=SessionDataRunsTest+UiApiTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compile error (`Reads`, `stepList`).
- [ ] **Step 3: Implement.** `Reads` holds three maps by normalized path. `run` builds `stepList` with the code of `runScenario` (one private method for both). `actionOf` gets the scenario from `reads.scenario(file)`. `SessionApprove.load`, `locate`, `hasUsable` and `usableEntry` read through `reads`.
- [ ] **Step 4: Run** the command of Step 2, then `mvn -B -pl smoker-cli -am test`. Expected: PASS, and the tests that existed pass without a change of their assertions.
- [ ] **Step 5: `types.ts` and `test-utils.tsx`.** Run `npm run build`. Expected: green.
- [ ] **Step 6: Commit** (`WP-16: run data with the step list, the approve state and notRun (R-68)`).

### Task 2: User settings: `settings.json`, the two requests, the theme in the page (R-67)

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/UiSettings.java`, `smoker-cli/src/test/java/smoker/cli/UiSettingsTest.java`
- Modify: `UiApi.java` (constructor 83, `routeOf` 281-316, `dispatch` 166-250), `UiServer.java` (`staticFile` 243-252), `UiCommand.java:105-127`
- Test: `UiApiTest.java`, `UiServerTest.java`
- Docs: `README.md` ("Web UI": the file, the two requests, who shares the setting), `docs/architecture.md` section 3c, `CLAUDE.md` (the constraint of the web UI names the settings file)

**Interfaces:**
- Produces: `final class UiSettings { static final String FILE = "settings.json"; UiSettings(Path home); synchronized String theme(); synchronized void setTheme(String theme) throws IOException; }`. `theme()` gives `system`, `dark` or `light`. `setTheme` throws `IllegalArgumentException` for another value, removes the key for `system`, keeps unknown keys, writes with `Json.writeAtomic`.
  `UiApi(SessionList list, Path cliJar, Path agentJar, UiRuns runs, SessionUndo undo, UiSettings settings)`; the constructor with 5 parameters stays for the tests and passes `null`: `theme()` then gives `system`, and a `PUT` gives 500. `String UiApi.theme()` for `UiServer`.
  Route name `settings` (`n == 1`, path `/settings`), handled before `session(r.get(1))`.
  `UiServer.staticFile`: when the bytes are those of `index.html` and `api.theme()` is `dark` or `light`, the text `<html lang="en">` is replaced one time by `<html lang="en" data-theme="dark">` or `...="light">`.

- [ ] **Step 1: Write the failing tests.**

```java
// UiSettingsTest
noFileIsSystem()                 // new UiSettings(home).theme() -> "system"
aThemeIsKeptForANewObject()      // setTheme("dark"); new UiSettings(home).theme() -> "dark"; file text contains "\"theme\"" and "dark"
systemRemovesTheKey()            // setTheme("light"); setTheme("system"); the file has no member "theme"
unknownKeysStay()                // file {"x":1,"theme":"dark"}; setTheme("light"); the file has "x" 1
aDamagedFileIsSystem()           // bytes "{" and bytes 0xFF: theme() -> "system"; setTheme("dark") then works
anotherValueIsRefused()          // setTheme("blue") and setTheme(null) -> IllegalArgumentException; no file
// UiApiTest
settingsGiveTheTheme()           // GET /settings -> {"theme":"system"}
aPutSetsTheTheme()               // PUT /settings {"theme":"dark"} -> 200 {"theme":"dark"}; GET -> dark
anUnknownThemeGives400WithTheField()   // status 400, field "theme", error "settings: the theme must be system, dark or light"
aWriteErrorGives500()            // home is a file, not a folder
// UiServerTest
thePageHasTheThemeOfTheSettings()      // PUT dark; GET / and GET /sessions/x/runs contain <html lang="en" data-theme="dark"> and <div id="root">
thePageOfSystemHasNoTheme()            // contains <html lang="en"> and not data-theme
aSecondServerOnTheSameHomeHasTheSameTheme()
theSettingsNeedTheToken()              // GET /api/v1/settings without the token -> 401
```

- [ ] **Step 2: Run** `mvn -B -pl smoker-cli -am test -Dtest=UiSettingsTest+UiApiTest+UiServerTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compile error (`UiSettings`).
- [ ] **Step 3: Implement.** The 400 has the form of `UiApi.java:121-124`. A read error prints one line `ui: settings.json was not readable (<reason>)` and gives `system`.
- [ ] **Step 4: Run** the command of Step 2, then `mvn -B -pl smoker-cli -am test`. Expected: PASS.
- [ ] **Step 5: Documents, commit** (`WP-16: the theme is a user setting in the home folder of ui (R-67)`).

### Task 3: Tokens, fonts, theme switch (R-67)

**Files:**
- Create: `src/styles/fonts.css`, `src/lib/theme.ts`, `src/lib/theme.test.ts`, `src/components/ThemeSwitch.tsx`, `src/components/ThemeSwitch.test.tsx`, `smoker-ui/licenses/OFL-Onest.txt`, `smoker-ui/licenses/OFL-Azeret-Mono.txt`
- Modify: `package.json`, `package-lock.json`, `vite.config.ts` (`build.assetsInlineLimit: 0`), `src/styles/tokens.css`, `src/styles/base.css`, `src/main.tsx` (import `fonts.css`), `src/api.ts`, `src/types.ts`, `src/components/Icon.tsx` (icons `screen`, `moon`, `sun`, `up`, `down`, `caret`), `src/components/TopBar.tsx` (renders `ThemeSwitch`)
- Docs: `README.md` (the fonts and their licence)

**Interfaces:**
- Produces: `getSettings(): Promise<Settings>`, `putSettings(body: Settings): Promise<Settings>` in `api.ts`.
  `lib/theme.ts`: `currentTheme(): Theme` (reads `document.documentElement.dataset.theme`; absent or another value gives `system`), `applyTheme(theme: Theme): void` (sets the attribute, or removes it for `system`), `saveTheme(theme: Theme): Promise<void>` (`applyTheme`, then `putSettings`; a failure is thrown, the attribute stays).
  `ThemeSwitch()`: `role="radiogroup"` with the accessible name `Theme`; three `role="radio"` buttons with the accessible names `System`, `Dark`, `Light` and `aria-checked`; the arrow keys move the choice; a failure shows `<p role="alert">The theme was not saved.</p>`.
  `tokens.css`: the table of "Tokens". The old variable names stay as aliases until Task 13: `--surface: var(--raised)`, `--sunken: var(--sel)`, `--border-strong: var(--border)`, `--field-border: var(--border)`, `--text: var(--ink)`, `--muted: var(--ink-2)`, `--accent-tint: var(--sel)`, `--fail-fg` and `--fail-border: var(--fail)`, `--warn-fg` and `--warn-border: var(--warn)`, `--idle-fg: var(--ink-2)`, `--idle-border: var(--seam)`, `--pass-fg: var(--pass)`, `--fail-bg`, `--warn-bg` and `--idle-bg: var(--bg)`; `--fs-*`, `--sp-*`, `--radius-*` and `--ease` stay.

- [ ] **Step 1: Install** `npm install --save-exact @fontsource-variable/onest@5.3.1 @fontsource-variable/azeret-mono@5.3.0`. Look in `node_modules/@fontsource-variable/onest/files/` for the files of the subsets `latin` and `latin-ext` on the axis `wght` (expected `onest-latin-wght-normal.woff2`, `onest-latin-ext-wght-normal.woff2`; the same for `azeret-mono`). Copy the licence file of each package to `smoker-ui/licenses/`.
- [ ] **Step 2: Write the failing tests.**

```ts
// theme.test.ts
it('reads system when the page has no attribute')            // currentTheme() === 'system'
it('reads the attribute of the page')                        // dataset.theme = 'dark' -> 'dark'; 'blue' -> 'system'
it('sets and removes the attribute')                         // applyTheme('light') -> attribute 'light'; applyTheme('system') -> no attribute
it('saves the theme with a PUT')                             // mockApi({'PUT /api/v1/settings': () => json({theme:'dark'})}); body {theme:'dark'}
it('keeps the theme of the page when the save fails')        // 500 -> rejects; attribute stays 'dark'
// ThemeSwitch.test.tsx
it('shows the three options and the present one as checked') // radiogroup 'Theme'; radio 'Dark' aria-checked true
it('a click changes the theme at once')                      // click 'Light' -> attribute 'light' before the answer comes
it('the arrow keys move the choice')
it('a failed save keeps the theme and says so')              // alert 'The theme was not saved.'; attribute 'light'
```

- [ ] **Step 3: Run** `npm test -- theme ThemeSwitch`. Expected: FAIL (no module).
- [ ] **Step 4: Implement.** `fonts.css` has four `@font-face` rules (two families, two subsets) with `font-display: swap`, `font-weight: 400 600` (Onest) and `400 500` (Azeret Mono), the `unicode-range` of the package CSS for each subset, and a `url()` to the file in `node_modules` (Vite copies it with a hash). `base.css` sets the body font, size and `font-variant-numeric: tabular-nums`. `System` follows the PC through CSS only (the media query for `:root:not([data-theme])`); jsdom cannot test it, so Task 13 Step 4 checks it in Chromium with an emulated colour scheme.
- [ ] **Step 5: Run** `npm run build`. Expected: green. Then check the output: `ls ../../../target/classes/smoker/ui/static/assets/*.woff2` gives 4 files; `grep -c "data:" ../../../target/classes/smoker/ui/static/assets/*.css` gives 0 for each file.
- [ ] **Step 6: Detector, README, commit** (`WP-16: tokens, fonts and the theme switch (R-67)`).

### Task 4: Primitives: panel, rows, status mark, history strip, title hook (R-67, R-72)

**Files:**
- Create: `src/components/Panel.tsx`, `RowList.tsx`, `StatusMark.tsx`, `HistoryStrip.tsx`, `FactRows.tsx`, `src/lib/useTitle.ts`, their `*.test.tsx`, `src/styles/panel.css`, `src/styles/controls.css`
- Modify: `src/components/Status.tsx` (`NOT_RUN`; `Status` renders `StatusMark` and the text), `Status.test.tsx`, `src/main.tsx` (CSS imports)

**Interfaces:**
- Produces:

```ts
export function Panel(p: { label: ReactNode; level?: 1 | 2; count?: ReactNode; actions?: ReactNode; className?: string; children: ReactNode })
// <section aria-labelledby> with the head (h1 or h2 with the label, the count, a spacer, the actions) and a body that scrolls
export function RowList(p: { label: string; children: ReactNode })           // <nav aria-label><ul>
export function Row(p: { to?: string; mark?: StatusValue; id?: string; name: ReactNode; sub?: ReactNode; value?: ReactNode;
  selected?: boolean; quiet?: boolean; failing?: boolean; actions?: ReactNode })
// <li>; with `to` the content is a NavLink, else a div. selected: aria-current="true", class `row--sel`, and scrollIntoView({ block: 'nearest' }) when it becomes selected
export function StatusMark(p: { value: StatusValue; label?: boolean })       // <svg data-mark>; label true: role="img" and aria-label with the status text; else aria-hidden
export function HistoryStrip(p: { items: { runId: string; startedAt: number; status: Status | 'NONE' }[]; to: (runId: string) => string; now?: number })
// newest at the right; each cell is a link with the accessible name `Run <formatTime>: <status text>`; data-cell = pass | fail | none
export function FactRows(p: { rows: { label: string; value: ReactNode }[] })  // <dl>
export function useTitle(title: string): void                                 // document.title = `${title} - s.smoker`
```

- [ ] **Step 1: Write the failing tests.** `StatusMark.test.tsx`: one test for each row of the table "Status values and marks" (`data-mark`, the class `pulse` for `RUNNING`, the accessible name with `label`, `aria-hidden` without it). `Status.test.tsx`: `NOT_RUN` shows `Not run`; `isFailing('NOT_RUN')` is false; `isFailing('STOPPED')` and `isFailing('RUNNING')` are false. `RowList.test.tsx`: `aRowWithAnAddressIsALink`, `theSelectedRowHasAriaCurrent`, `theSelectedRowScrollsIntoView` (spy on `Element.prototype.scrollIntoView`), `aQuietRowKeepsItsText`. `HistoryStrip.test.tsx`: `theNewestRunIsTheLastCell` (items come newest first, as the API gives them), `eachCellIsALinkWithANameOfTheRunAndTheStatus`, `aFailedCellHasDataCellFail`, `noItemGivesNoStrip`. `Panel.test.tsx`: `thePanelIsARegionWithTheNameOfItsHead`, `levelOneGivesAnH1`.
- [ ] **Step 2: Run** `npm test -- StatusMark Status RowList HistoryStrip Panel`. Expected: FAIL.
- [ ] **Step 3: Implement** with the CSS of the mockup (`.panel`, `.ph`, `.pb`, `.r`, `.m`, `.strip`, `.kv`, `.btn`, `.seg`, `.tabs`, `.write`). The marks are SVG in `StatusMark.tsx`, not CSS shapes. A passed cell of the strip is 8 px high in `--border`, a failed cell 16 px in `--fail`, another cell an outline in `--border`.
- [ ] **Step 4: Run** `npm run build`. Expected: green.
- [ ] **Step 5: Detector, commit** (`WP-16: panel, rows, status marks and the history strip (R-67, R-72)`).

### Task 5: Frame: top bar, navigation, session menu, load rules (R-69, R-72)

**Files:**
- Create: `src/components/AppBar.tsx`, `AppBar.test.tsx`, `SessionMenu.tsx`, `SessionMenu.test.tsx`, `src/lib/reload.ts`, `src/lib/reload.test.ts`, `src/styles/frame.css`
- Modify: `src/pages/Shell.tsx`, `src/pages/SessionLayout.tsx`, `src/router.tsx`, `src/components/TopBar.tsx`, `src/components/Page.tsx`, `src/router.test.tsx`, each page test that asserts a breadcrumb
- Delete: `src/components/Breadcrumb.tsx`, `Breadcrumb.test.tsx`, `SessionTabs.tsx`, `src/revalidate.test.tsx` (its cases move to `reload.test.ts`)

**Interfaces:**
- Consumes: `ThemeSwitch` (Task 3), `SESSION_ROUTE`, `useRouteLoaderData`.
- Produces: `Shell` renders a skip link to `#main`, `<AppBar />`, and the outlet in `<div id="main" class="frame">`.
  `AppBar()`: the wordmark (link to Home); in a session the navigation (`<nav aria-label="Session">` with the five links and `aria-current="page"`; `Scenarios` is current for each address below `scenarios` and for `record`, `Runs` for each address below `runs`); a spacer; `SessionMenu`; `ThemeSwitch`; a slot `<div id="runcontrol">` (Task 7 fills it). Below 760 px the navigation is a menu button `Menu` with the same links.
  `SessionMenu({ session }: { session: SessionDetail })`: a button with the session name (mono, `aria-haspopup="menu"`, `aria-expanded`); it loads `getSessions()` when it opens; entries are links to each session and `All sessions` (Home); Escape and a click outside close it and give the focus back to the button.
  `lib/reload.ts`: `sectionOf(pathname: string): string` (the fourth path part: `''`, `scenarios`, `runs`, `names`, `settings`, `record`) and `reloadFor(own: string[]): (a: ShouldRevalidateFunctionArgs) => boolean`. Rule: true when a parameter of `own` changes; true when `sectionOf` changes; false when only the query changes; for the same address `a.defaultShouldRevalidate`; else false. The session route uses `reloadFor(['id'])`, the run route `reloadFor(['id', 'runId'])`. `freshOnNewPath` goes.
  Transition for the pages that are not rebuilt yet: `TopBar` ignores `crumbs` and renders its `children` in `<div class="pagebar">`; `Page` stays. `SessionLayout` renders only the outlet. `useSession`, `sessionCrumbs` and `SessionRoute` stay.

- [ ] **Step 1: Write the failing tests.**

```ts
// reload.test.ts (reloadFor(['id']) and reloadFor(['id','runId']))
it('loads again when the session changes')
it('loads again when the section of the top bar changes')        // /sessions/s -> /sessions/s/runs
it('does not load again for another step of the same run')       // /sessions/s/runs/r/a/s001 -> .../a/s002: false for the session and the run
it('does not load again when only the query changes')            // ?tab=
it('follows the default for the same address')                   // revalidate(): defaultShouldRevalidate true -> true
it('loads the run again when the run changes')
// AppBar.test.tsx
it('shows the wordmark and the theme switch outside a session')  // no navigation, no session menu
it('shows the five links in a session and marks the present one')
it('marks Scenarios on the record page and Runs on a step of a run')
it('has a skip link to the main region')
// SessionMenu.test.tsx
it('opens with the sessions and All sessions'), it('Escape closes it and gives the focus back')
// router.test.tsx: a click from one step of a run to another calls GET /api/v1/sessions/s one time
```

- [ ] **Step 2: Run** `npm test -- reload AppBar SessionMenu router`. Expected: FAIL.
- [ ] **Step 3: Implement.** Layout: `body` is a grid of 44 px and the rest; `.frame` has `min-height: 0`; below 760 px the window scrolls.
- [ ] **Step 4: Run** `npm run build`. Expected: green (the page tests that asserted a breadcrumb or a tab of `SessionTabs` assert the navigation of the top bar).
- [ ] **Step 5: Detector, commit** (`WP-16: the frame with the top bar and the load rules (R-69, R-72)`).

### Task 6: Run workbench: a finished run (R-68)

**Files:**
- Create: `src/lib/runView.ts`, `runView.test.ts`, `src/pages/RunWorkbench.tsx`, `RunWorkbench.test.tsx`, `src/pages/RunStepDetail.tsx`, `RunStepDetail.test.tsx`, `src/pages/RunScenarioFacts.tsx`, `src/components/StepDetail.tsx` (the tabs and bodies of `RunStep.tsx:18-150`), `src/styles/views.css`
- Modify: `src/router.tsx`, `src/pages/Run.tsx` (keeps only the choice between `RunLivePage` and the workbench until Task 7), `src/components/ApproveControl.tsx`, `ApproveControl.test.tsx`, `src/components/Diffs.tsx` (the expected line is neutral, the actual line has `--fail`)
- Delete: `src/pages/RunScenario.tsx`, `RunStep.tsx` and their tests (each case moves to a new test file)

**Interfaces:**
- Consumes: Task 1 types, `Panel`, `RowList`, `Row`, `HistoryStrip`, `useRunData`, `useRunId`, `ApproveControl`, `UndoLine`, `useTabParam`, `getScenarioStep`, `getScenario`, `undoScenario`.
- Produces (`lib/runView.ts`):

```ts
export type Entry = RunDetail['scenarios'][number]
export type Target = { key: string; stepId?: string }
export const failedStatus = (s: Status) => s === 'FAIL' || s === 'ERROR' || s === 'HANG'
export const failedScenario = (e: Entry) => failedStatus(e.status) && !e.notRun
export function orderScenarios(list: Entry[]): Entry[]      // failed, then NO_GOLDEN, then the others that ran, then notRun; the order of the run inside a group
export function failures(run: RunDetail): Target[]          // over orderScenarios: each failed step of stepList; a failed scenario without a failed step gives { key }
export function firstTarget(run: RunDetail): Target | null  // failures()[0], else the first of orderScenarios, else null
export function nextFailure(list: Target[], at: Target, dir: 1 | -1): Target | null   // no wrap; `at` not in the list: the first (dir 1) or the last (dir -1)
export function verdict(run: RunDetail): { text: string; tone: 'fail' | 'warn' | 'plain'; second: string }   // the texts of "New texts"
export function scenarioValue(e: Entry): string             // `s003 · 1 difference`, `s001 · 2 log hits`, `1 log hit`, `no golden`, `Not run`, `4 steps`
```

  Routes below `runs/:runId` (`element: <RunRoute />` stays; its child is the workbench): index `RunIndex` (`<Navigate replace>` to `firstTarget`; a run without a scenario shows the state of spec 9.2); `:key` `RunScenarioFacts`; `:key/:stepId` `RunStepDetail` (loader `getRunStep`).
  `RunWorkbench` renders panel 1 (`Run · <time>`, the verdict, the scenario rows, the fold `Run details`), panel 2 (the steps of the scenario of the address from `stepList`, alert rows for note, error and warnings, `Next failure`, below the rows the scenario `ApproveControl`) and `<Outlet />` as panel 3. Keys `J` and `K` (no modifier key, focus not in `input`, `textarea`, `select`, `[contenteditable]`, `[role=menu]`) navigate to `nextFailure`. Below 1100 px panel 1 is a `select` in the head of panel 2; below 760 px the order is panel 3, 2, 1 and a link `Back to the steps`.
  `ApproveControl`: a refusal text shows without its server prefix (the text up to the first `: ` when it is `approve`, `record`, `run` or `ui`); new optional prop `undo?: ReactNode`, rendered below the control when the state is `done`.
  `RunStepDetail` loads the history (`getScenarioStep`) and, when `approve.state` is `done`, the scenario (`getScenario`) after its first render; a failure of these two requests shows nothing. It gives `UndoLine` as `undo` when `scenario.undo?.what === 'approve'`.

- [ ] **Step 1: Write the failing tests.**

```ts
// runView.test.ts
it('orders failed, no golden, passed, not run and keeps the order of the run inside a group')
it('lists each failed step, and the scenario for a failure without a failed step')
it('a scenario that did not run is not a failure')
it('the first target is the first failure, else the first scenario, else null')
it('next and previous failure do not wrap')
it.each([...])('verdict')   // 2 FAIL + 1 NO_GOLDEN + 3 PASS, 14200 ms -> { text: '2 failed', tone: 'fail', second: '1 no golden · 3 passed · 14.2 s' };
                            // stopped -> 'Stopped'; NO_RESULT -> 'No result'; 1 NO_GOLDEN + 2 PASS -> '1 no golden', tone 'warn'; all PASS -> 'Passed'
// RunWorkbench.test.tsx
it('opens a failed run on its first failed step')                       // address becomes .../greet/s003 with replace; the three panels show
it('opens a passed run on its first scenario')
it('a click on a scenario selects its first failed step')
it('Next failure and the key J go to the next failed step over scenarios; K goes back')
it('the key J does nothing in a field and with Ctrl')
it('Next failure is disabled after the last failure')
it('a step without an action shows its id only')
it('a key with a blank and a non-ASCII character is selected')          // 'orders create ü'
it('two hundred steps render and the selected one is in view')
it('a scenario that did not run shows Not run and is not counted as failed')
it('a run without a result shows the alert and the CLI output')         // the texts of today
it('the scenario approve is below the steps, one time')
// RunStepDetail.test.tsx: the 31 cases of RunStep.test.tsx (tabs and their show rules, the token on the screenshot address,
// the approve texts and refusals, the 404 text), and:
it('shows the history strip of the step with a link for each run')
it('a failed history request shows no error')
it('after an approve the undo line shows below the control')
it('a refusal shows without the server prefix')                         // 'approve: a newer run of this scenario exists' -> 'a newer run of this scenario exists'
```

- [ ] **Step 2: Run** `npm test -- runView RunWorkbench RunStepDetail ApproveControl`. Expected: FAIL.
- [ ] **Step 3: Implement.** `StepDetail` takes the code of `RunStep.tsx:18-150` without a logic change. The golden line of a difference has the class of neutral text; only the line of the run has the fail colour.
- [ ] **Step 4: Run** `npm run build`. Expected: green.
- [ ] **Step 5: Detector, README ("Web UI": the run pages), commit** (`WP-16: the run workbench for a finished run (R-68)`).

### Task 7: Live run: one stream in the frame, the run control, the live workbench (R-68, R-69)

**Files:**
- Create: `src/lib/liveRun.tsx`, `liveRun.test.tsx`, `src/components/RunControl.tsx`, `RunControl.test.tsx`, `src/pages/RunLivePanels.tsx`, `RunLivePanels.test.tsx`
- Modify: `src/pages/Shell.tsx` (the provider), `src/components/AppBar.tsx` (renders `RunControl` in a session), `src/pages/RunWorkbench.tsx`, `src/pages/Run.tsx`
- Delete: `src/pages/RunLive.tsx`, `RunLive.test.tsx` (each of its 28 cases moves to a new test file)

**Interfaces:**
- Consumes: `RunLive.tsx:61-231` (the stream, `check`, the loop after `end` with `LOADS_AFTER_END = 10`, the stop control and its focus rule), `runEventsUrl`, `startRun`, `stopRun`, `getRun`, `getScenario`, `getRunScenario`.
- Produces:

```ts
// lib/liveRun.tsx
export type LiveRun = { runId: string; live: RunLive | null; ended: boolean; stale: boolean; gaveUp: boolean; stopping: boolean; now: number; sendStop: () => Promise<void> }
export function LiveRunProvider(p: { children: ReactNode })   // opens the stream when the session data has run.activeRun of this session; closes it at `end` and when the session of the address changes
export function useLiveRun(): LiveRun | null                  // null: no run of this session is in progress
export const doneOf = (live: RunLive) => ({ done: live.scenarios.filter((s) => s.state === 'done').length, total: live.scenarios.length })
```

  At `end` the provider calls `revalidate()` up to 10 times with 1 s between two calls, until the session data has no `activeRun` of this session; then `gaveUp` (the text of today).
  `RunControl()`: `run.canRun` gives the button `Run` (class primary only when `sectionOf(pathname) === ''`); a click calls `startRun`, then `navigate(paths.run(id, runId))` and `revalidate()`; a 409 shows its text (without the prefix) below the button with `role="alert"`. A live run of this session gives the `StatusMark` `RUNNING`, the link `Running… <done>/<total>` to the run, and `Stop run` with the question of today in a menu below the control (focus to `Stop`; after `Continue` back to `Stop run`; after the request to the link). The other reasons (`noAgent`, `active` of another session, `activeRecord`, `invalid`) give the disabled button `Run` and the text of today as the second text with its link.
  `RunLivePanels`: panel 1 rows from `live.scenarios` (`Waiting`, `Running` with `<doneSteps>/<steps>`, or the status); the running scenario is selected until the user selects another one. Panel 2: for a `done` scenario the steps of `getRunScenario` (links to the step detail, as Task 6); for a `running` or `waiting` scenario the steps of `getScenario`: the first `min(doneSteps, count)` rows without a mark and with the id in `--ink`, the row of `currentStep` with `RUNNING`, the rows after it with `WAITING`, `firstFailedStep` with `FAIL`, `attempt` 2 with the second text `second try in a new JVM`; these rows are not links. Panel 3 without a selected step: the live facts (state, done steps, the current step, the time since the start) in a region with `role="status"` and `aria-live="polite"`, and the three alerts of today (offline, closed, gave up). At `end`, when the address has no step, the workbench navigates to `firstTarget` of the loaded run with `replace`.

- [ ] **Step 1: Write the failing tests.** Move each case of `RunLive.test.tsx` to the file of the element that now has the behavior, with the same assertions on texts, roles and requests. Add:

```ts
// liveRun.test.tsx
it('opens one stream for a session with an active run and none without one')
it('two components that read the live run give one EventSource')
it('closes the stream at end and loads the session and the run again')
it('gives up after ten loads')                                            // fake timers
// RunControl.test.tsx
it('Run starts a run and opens its workbench')                            // POST .../runs -> 201 {id}; address .../runs/<id>
it('a refused start shows its reason')                                    // 409 'run: a run is in progress' -> alert 'a run is in progress'; no navigation
it('a stream that drops keeps the run control in progress')               // error event, readyState CLOSED: no enabled Run button
it('Run is the primary button on the workplace only')
it('shows Running… 1/3 with a link to the run')
it('Stop run asks, sends the request, and gives the focus to the link')
it('a recording in progress disables Run and shows the text of today')
// RunLivePanels.test.tsx
it('a waiting scenario shows the steps of the scenario file with Waiting')
it('more done steps than the file has gives no error')
it('a finished scenario of a run in progress shows its real step marks and links')
it('at the end the view goes to the first failed step when no step is selected')
it('at the end the view stays on the step that the user selected')
```

- [ ] **Step 2: Run** `npm test -- liveRun RunControl RunLivePanels`. Expected: FAIL.
- [ ] **Step 3: Implement.** Move the code; do not change the stream rules (one `EventSource`, close on `end` and on unmount, `check` on `error`).
- [ ] **Step 4: Run** `npm run build`. Expected: green.
- [ ] **Step 5: Detector, README ("Run from the UI", "Live page of a run"), commit** (`WP-16: one run stream in the frame, the run control and the live workbench (R-68, R-69)`).

### Task 8: Session workplace and the run list (R-69)

**Files:**
- Create: `src/lib/needsAction.ts`, `needsAction.test.ts`, `src/pages/Workplace.tsx`, `Workplace.test.tsx`
- Modify: `src/router.tsx` (the index route of a session: loader and element), `src/pages/Runs.tsx`, `Runs.test.tsx`
- Delete: `src/pages/Overview.tsx`, `Overview.test.tsx` (each of its 19 cases moves to `Workplace.test.tsx` or `RunControl.test.tsx`)

**Interfaces:**
- Consumes: `useSession`, `useLiveRun`, `getRuns`, `getRun`, `runView.ts`, `RunCommand`, `Panel`, `Row`.
- Produces: loader `loadWorkplace(id: string): Promise<{ runs: RunSummary[]; last?: RunDetail }>` (`getRuns`, then `getRun` of the newest run when there is one; a failure of `getRun` gives no `last`).

```ts
// lib/needsAction.ts
export type ActionItem =
  | { kind: 'failed'; key: string; name: string; stepId?: string; differences: number; logHits: number; to: string }
  | { kind: 'approve'; key: string; name: string; steps: number; to: string }
  | { kind: 'noGolden'; count: number; to: string }
  | { kind: 'names'; count: number; to: string }
  | { kind: 'running' }
export function needsAction(session: SessionDetail, last: RunDetail | undefined, live: boolean): ActionItem[]
```

  Rules (spec 8.1): `live` gives one `running` item in place of the scenario items. Else, over `orderScenarios(last.scenarios)`: a `failedScenario` gives `failed` (target `firstFailedStep`, else the scenario); else `approve.state === 'open'` gives `approve` with `approve.steps.length`. `noGolden` when `session.withoutGolden > 0` and no `approve` item exists. `names` when `session.names.newCount > 0`.
  `WorkplacePage`: panels `Needs action` (360 px, the count in the head), `Last run · <time>` (the verdict and one row for each scenario with `scenarioValue`; with a live run the rows of `RunLivePanels` panel 1), `Runs` (320 px: the 10 newest runs as rows with the time in mono, the mark of `runStatus` and `failed/total`, or the status text for `Stopped` and `No result`; the link `All runs`; the fold `Run from a terminal`). The states of a damaged session, a missing folder and no scenario keep their texts of today as one alert row in panel 2.
  `RunsPage`: one panel over the full width with a `table`: time, label, status, `failed/total`, the first failed scenario; a row is a link to the run.

- [ ] **Step 1: Write the failing tests.**

```ts
// needsAction.test.ts
it('a failed scenario gives one row, also when it needs an approve')
it('a scenario with an open approve that did not fail gives Approve n steps')
it('no golden shows only when no approve row shows')
it('new names give a row'), it('a live run gives one row in place of the scenario rows')
it('a scenario that did not run gives no row'), it('no run and nothing to do gives an empty list')
// Workplace.test.tsx
it('one click on the first row of Needs action shows the failed step')     // the link goes to paths.runStep(...)
it('shows the verdict and the scenarios of the last run')
it('shows No run yet. Start a run. without a run'), it('shows Nothing to do. after a passed run')
it('shows the ten newest runs and All runs'), it('the run command is in the fold Run from a terminal')
it('a damaged session shows its error of today')                            // the texts of Overview.test.tsx
```

- [ ] **Step 2: Run** `npm test -- needsAction Workplace Runs`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm run build`. Expected: green.
- [ ] **Step 5: Detector, README ("Web UI": the session page), commit** (`WP-16: the session workplace (R-69)`).

**Owner preview after Task 8:** the controller builds the jar, starts `ui` with the demo session and shows the workplace and the run workbench to the owner (not a gate; findings go into the next tasks).

### Task 9: Scenario workbench: view mode (R-70)

**Files:**
- Create: `src/pages/ScenarioWorkbench.tsx`, `ScenarioWorkbench.test.tsx`, `src/pages/ScenarioPanels.tsx`, `ScenarioPanels.test.tsx`, `src/pages/ScenarioStepDetail.tsx`, `ScenarioStepDetail.test.tsx`
- Modify: `src/router.tsx`, `src/components/RecordStart.tsx` (style only)
- Delete: `src/pages/Scenarios.tsx`, `Scenario.tsx`, `ScenarioStep.tsx` and their tests (each case moves)

**Interfaces:**
- Produces: routes below a session:

```
scenarios                 loader getScenarios        <ScenarioWorkbench />   panel 1 and <Outlet />
  index                                              <ScenarioIndex />       <Navigate replace> to the first scenario, or the empty state of spec 10.3
  :key/edit               loader getScenarioEdit     (Task 10; until then <ScenarioEditPage /> of today)
  :key                    loader getScenario         <ScenarioPanels />      panel 2 and <Outlet /> as panel 3
    index                                            <ScenarioFacts />
    :stepId               loader getScenarioStep     <ScenarioStepDetail />
```

  The route `scenarios` uses `reloadFor(['id'])`; the route `:key` loads again when `key` changes and for the same address (after an undo, a save, a recording).
  Panel 1: head `Scenarios`, the count, `RecordNew` (the form opens inline in the panel); rows: the mark of `lastStatus` (`NO_RUN` without one), the name, `<n> steps`, and ` · no golden` when `golden` is false. Panel 2: head with the scenario name as `h1`, `Edit` (link to `paths.scenarioEdit`), `RecordMore`; the first row is `UndoLine` when the scenario has `undo`; then the step rows (id, name or action, the marks `no golden` and `before wait` of today). Panel 3, no step: `FactRows` (the file with `CopyText`, the description, the time limits, the ignore rules). Panel 3, a step: the action, `Changes of <id>`, and the history as rows (time, status) with links to the step in each run.

- [ ] **Step 1: Write the failing tests.** Move the 17 + 20 + 18 cases of `Scenarios.test.tsx`, `Scenario.test.tsx` and `ScenarioStep.test.tsx` with their assertions on texts, roles and requests. Add: `theListGoesToTheFirstScenario` (replace), `noScenarioShowsTheEmptyStateAndTheFolderPath`, `aClickOnAnotherScenarioLoadsOnlyThatScenario` (`GET .../scenarios` one time), `theUndoLineIsTheFirstRowAndItsQuestionIsTheOneOfToday`, `noWriteControlIsAvailableDuringARunOrARecording` (the reasons of `RecordStart.tsx:43-47` and `UndoLine.tsx:38`).
- [ ] **Step 2: Run** `npm test -- ScenarioWorkbench ScenarioPanels ScenarioStepDetail`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm run build`. Expected: green.
- [ ] **Step 5: Detector, README ("Web UI": the scenario pages), commit** (`WP-16: the scenario workbench, view mode (R-70)`).

### Task 10: Scenario workbench: edit mode (R-70)

**Files:**
- Create: `src/pages/ScenarioEditPanels.tsx`, `ScenarioEditPanels.test.tsx`
- Modify: `src/router.tsx`, `src/components/StepForm.tsx`, `ComponentPicker.tsx` (style only; their tests pass without a change of their assertions)
- Delete: `src/pages/ScenarioEdit.tsx`, `ScenarioEdit.test.tsx` (each of its 28 cases moves)

**Interfaces:**
- Consumes: `lib/scenarioEdit.ts` (no change), `StepForm`, `Ask`, `saveScenario`, `getComponents`, `useBlocker`.
- Produces: `ScenarioEditPanels()` renders panel 2 and panel 3 below `ScenarioWorkbench`. Panel 2: head `<name> · edit`, the tag `not saved` when the draft changed, `Cancel`, `Save` (primary; the rule of today for its availability); rows with the selection; the selected row has `Move up`, `Move down` and `Delete` (icons with accessible names); `Add step` below the rows; the questions of today (`Ask`) for the dry run, for the leave and for the conflict show in panel 2 above the rows. Panel 3: tabs `Step` (`StepForm` for the selected row or for the new step) and `Scenario settings` (the content of the fold `Settings and file` of today).
  The logic of `ScenarioEdit.tsx:72-372` moves without a change: `guarded`, `fail`, `write`, `save`, the version, `problems`, `limitErrors`, the remount for each new loader object, `beforeunload`, `useBlocker` (a click on another scenario in panel 1 changes the pathname, so the question shows).

- [ ] **Step 1: Write the failing tests.** Move the 28 cases with their assertions. Add: `aClickOnAnotherScenarioWithADraftAsksTheLeaveQuestion`, `aFieldProblemOfANewStepOpensTheFormInPanelThreeWithTheFocusOnTheField` (the P1 of the WP-12 audit), `theScenarioSettingsAreATab`.
- [ ] **Step 2: Run** `npm test -- ScenarioEditPanels StepForm ComponentPicker`. Expected: FAIL for the new file.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm run build`. Expected: green.
- [ ] **Step 5: Detector, README ("Scenario editor"), commit** (`WP-16: the scenario workbench, edit mode (R-70)`).

### Task 11: Record page (R-71)

**Files:**
- Create: `src/lib/useRecording.ts` (the state, the refs, `apply`, `load`, the stream and the commands of `Record.tsx:112-345`, without a logic change)
- Modify: `src/pages/Record.tsx`, `Record.test.tsx`, `src/components/RecordStepList.tsx`, `RecordWaitForm.tsx`, `RecordingLine.tsx` (style; `RecordStepList` uses `Row`)

**Interfaces:**
- Produces: `RecordPage` layout (spec section 11): the state line (the mark and the phase text, the scenario name in mono, `Saved` or `Not saved`, a spacer, `Save`, and `End recording` with 16 px of space before it); the panel `Steps` (head: `Record` or `Pause`, `Pick`, `Wait for…`, a gap, `Rename`, `Group`, `Move up`, `Move down`, `Delete`; the rows; the message line as the last row with `role="status"` and `aria-live="polite"`); the side panel (420 px) with the head `Preview · <id>`, `Pick` or `Wait for…`.
  The message line shows the newest of: the save answer as `Saved. <n> steps, <m> goldens.` (from `SaveAnswer.steps` and `snapshots`), an error text of a command, the agent status text (`state.status.text`) when it is newer than the last message of the page. It does not show the draft file names. It keeps its height when it is empty.
  `Save` has the primary class only when `state.unsaved` is true. The scenario name is a link to `paths.scenario` when `state.newScenario` is false or `state.savedAt` is set.
  Focus: after `Cancel` of a form, `Add step`, `Save`, the end of `Rename`, `Cancel` of the end question and `End without save`, the focus goes to the control that opened the form, or to the selected step row when that control is gone.

- [ ] **Step 1: Write the failing tests.** The 37 cases of `Record.test.tsx` keep their assertions on requests, texts and roles (a text of the old status line that this task removes changes to the message line). Add:

```ts
it('shows one state line and one message line')                       // one element with data-testid stateline; one role=status message line
it('after a save the message line says Saved. 3 steps, 3 goldens. and names no file')
it('a new message replaces the old one')
it('Save is primary only with something to save')
it('the name is text before the first save of a new scenario and a link after it')
it.each(['Cancel of Wait for', 'Add step', 'Save', 'Rename', 'Cancel of the end question', 'End without save'])('%s gives the focus back')   // document.activeElement is not document.body
it('the side panel shows Pick with the hover text and Wait for with the picked values')
```

- [ ] **Step 2: Run** `npm test -- Record`. Expected: FAIL for the new cases.
- [ ] **Step 3: Implement.** Extract `useRecording` first and run the old tests (green), then change the layout.
- [ ] **Step 4: Run** `npm run build`. Expected: green.
- [ ] **Step 5: Detector, README ("Recording page"), commit** (`WP-16: the record page (R-71)`).

### Task 12: Home, New session, Settings, Names, error pages (R-67, R-72)

**Files:**
- Modify: `src/pages/Home.tsx`, `NewSession.tsx`, `Settings.tsx`, `Names.tsx`, `RouteError.tsx`, `src/components/PageState.tsx`, `SessionFields.tsx`, `RemoveFromList.tsx`, `Field.tsx`, `CopyText.tsx`, `Tabs.tsx`, `Ask.tsx`, `UndoLine.tsx`, `RunCommand.tsx` and their tests
- Delete: `src/components/TopBar.tsx`, `Page.tsx`, `Rows.tsx`, `Rows.test.tsx` when no file imports them

**Interfaces:**
- Produces: each page renders `Panel`s in the frame and calls `useTitle`. Home: one panel, a row for each session (name, path in mono, the mark and the time of the last run, the scenario count), an alert row for a damaged or missing session, `New session` (primary). New session and Settings: the form in a panel of 640 px, the facts (`basic`, the suite) in a second panel. Names: the counts as `FactRows`, `Write baseline` alone at the right with its question and its undo line, then the table. Error and not found: one panel with the alert row and a link to Home. An alert is a row with a mark and a seam, not a box with a tint.
  The functions, texts, requests and the password rule of these pages do not change.

- [ ] **Step 1: Change the tests** only where they assert a class name, a breadcrumb or `main.page`: assert the role or the text in place. No assertion on a text, a request or a role of today goes.
- [ ] **Step 2: Implement**, one page at a time; after each page `npm test -- <Page>`.
- [ ] **Step 3: Run** `npm run build`. Expected: green. `grep -rn "TopBar\|components/Page\|components/Rows" src` gives no line.
- [ ] **Step 4: Detector, commit** (`WP-16: Home, New session, Settings, Names and the error pages (R-67, R-72)`).

### Task 13: CSS clean-up and the measured contrast (R-67)

**Files:**
- Modify: `src/styles/tokens.css` (the aliases of Task 3 go), `src/styles/*.css`, `src/main.tsx`
- Delete: `src/styles/components.css` when each of its rules has no user

- [ ] **Step 1:** For each class selector of `components.css`: `grep -rn "<class>" src --include=*.tsx`. A class without a user goes. A class with a user moves to the file of its component group with the new tokens.
- [ ] **Step 2:** Remove the alias variables. `grep -rn "var(--surface)\|var(--sunken)\|var(--muted)\|var(--text)\|var(--fs-1\|var(--radius-box)" src` gives no line.
- [ ] **Step 3: Run** `npm run build`, then `caffeinate -d mvn -B package`. Expected: green.
- [ ] **Step 4: Measure.** Start `ui` with the demo session (the command of `CLAUDE.md`). With Playwright (Chromium) at 1280 px and 480 px, dark and light, on the workplace, the run workbench (failed step), the scenario workbench (view and edit) and the record page: read the computed colours of each visible text and of each mark, focus ring and field border against its ground. Expected: text 4.5:1 or more, the others 3:1 or more; `document.documentElement.scrollWidth <= innerWidth` at 480 px. A value below the limit: correct the token or the rule, and write the measured values into the commit message.
- [ ] **Step 5:** `impeccable detect --json smoker-ui/src/main/frontend/src` gives `[]`. Commit (`WP-16: CSS clean-up and measured contrast (R-67)`).

### Task 14: Documents and the check procedure

**Files:**
- Modify: `README.md` ("Web UI" and the sections of each page; the names of pages and controls that changed), `docs/architecture.md` (section 3c: the frame, the routes, the stream in the frame, the settings, the new fields), `docs/development-plan.md` (the WP-16 task list with DONE marks and the state), `CLAUDE.md` (a state section for WP-16, the constraint of the web UI, the UI build command), `docs/superpowers/specs/2026-11-29-wp-10-web-ui-sessions-design.md` (one note in section 8: `DESIGN.md` replaces "Look: Quiet" and rule 8)
- Create: `docs/wp-16-windows-check.md` (the procedure for the owner, checks Y-1 to Y-n for the six points of the completion criterion and for the theme after a restart of `ui` on another port)

- [ ] **Step 1:** Search the documents for each name that changed: `grep -n "Overview\|breadcrumb\|Open run\|SessionTabs\|localStorage" README.md docs/architecture.md CLAUDE.md`. Correct each line.
- [ ] **Step 2:** Write the procedure in full STE (skill `anthropic-skills:asd-ste100`).
- [ ] **Step 3:** Commit (`WP-16: documents and the Windows check procedure`).

### Task 15: Verification, finish review and `DESIGN.md`

- [ ] **Step 1:** `caffeinate -d mvn -B verify`, then `caffeinate -d mvn -B verify -Plocale-tr` (the screen of the Mac unlocked). Expected: all modules pass; `SelfTestIT` passes without a change of its assertions. Record the test counts.
- [ ] **Step 2:** A live `ui` with the demo session in Chromium at 1280 px and 480 px, dark and light: each view and its states (a run with a failure, a run in progress, a stopped run, a run without a result, the editor with a check error, a recording in each phase, the empty and error states, the theme after a restart of `ui` with `--port 0`). Record what was looked at and what was not.
- [ ] **Step 3:** The agent `impeccable:impeccable-finish-reviewer` (fresh context) reviews the build against the direction contract and the chosen sketch `.impeccable/mocks/decision/console-5.html`. One fix wave for its material fixes.
- [ ] **Step 4:** The agent `impeccable:impeccable-documenter` writes `DESIGN.md` and `.impeccable/design.json` from the built UI. Commit them.
- [ ] **Step 5:** Final review of the whole branch (the most capable model), one fix wave, the builds of Step 1 again.
- [ ] **Step 6:** With the OK of the owner: push `hosted-check/wp-16-ui-redesign`; the three jobs of the Windows workflow pass.
- [ ] **Step 7:** With the OK of the owner: the pull request (it lists the documents that changed). After the merge: the owner check on `p2.product` with `docs/wp-16-windows-check.md`; the report `docs/wp-16-windows-report.md`. WP-16 is code complete after Step 6 and complete after this step.
