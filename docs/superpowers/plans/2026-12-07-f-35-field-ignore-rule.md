# F-35 Field Ignore Rule Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A scenario rule `ignore.fields` that skips named attributes of the components whose path matches a regex, with an editor field and a one-click `Ignore this attribute` on the step page of a run.

**Architecture:** The rule lives in `IgnoreRules` (`smoker-core`), so the replay diff, the approve and the recorder preview get it from one place. `ScenarioCheck` checks it before each write of the server. The server gets one write request (`SessionIgnore`), which reuses the stale-run check of the approve and the undo store. The UI gets a line syntax for the editor and a button on the difference row.

**Tech Stack:** Java 8 (`--release 8`), Gson (relocated), JUnit 4, React + TypeScript, Vitest, Maven.

**Spec:** `docs/superpowers/specs/2026-12-07-f-35-field-ignore-rule-design.md`

## Global Constraints

- Java 8 source level: no `var`, no `List.of`, no `String.isBlank`, no `Files.readString`.
- No new dependency. Gson only (relocated `smoker.shaded.gson`).
- All case conversion uses `Locale.ROOT`.
- The known attribute names are exactly: `type`, `text`, `title`, `visible`, `enabled`, `selected`, `rowCount`, `itemCount`, `selectedIndex`, `items`, `cells`.
- A field rule never hides `MISSING` or `UNEXPECTED`.
- The golden does not change: `approve` and the recorder keep writing the full snapshot.
- An old scenario without `fields` gives exactly the results of today.
- The server writes a scenario file only on a request of the user, never while a run or a recording of the session is in progress, with an undo copy in `<home>/undo/` first.
- Each server refusal text of the new request starts with `ignore: `; the page shows it without that prefix.
- UI copy, verbatim: field label `Ignored attributes of a component`; hint `One rule on each line: the attributes, a space, the path regex. Example: text @SettingsDialog\.modelField$`; button `Ignore this attribute`; question `Ignore <attribute> of <component name> in all steps of this scenario?` with `Ignore` and `Cancel`; success `Ignored. The next run does not compare it. You can take it back.`
- Documentation is in Simplified Technical English. State only facts that a build, a test or a run showed; mark the rest "not tested".
- Run `mvn -B verify` and `mvn -B verify -Plocale-tr` after every change to `smoker-agent` or `smoker-core`. One Maven build at a time; never in the background.

## Review Focus

1. A path with regex metacharacters (`[Settings]/#@SettingsDialog.modelField`, `$` in a name): the regex made by the button must match that path only. Test in Task 4.
2. A scenario file with `"fields": null`, `"ignore": null` or no `ignore`: the reader, the diff and the request must not throw. Tests in Tasks 1 and 4.
3. A difference line of a list or a table (`.items[3]`, `.cells[2][1]`, the count lines): the button maps it to `items` or `cells`, and the rule then skips all those lines. Tests in Tasks 1 and 4.
4. Two editor lines with the same regex, and a regex that contains spaces: the text round-trips unchanged. Test in Task 5.
5. The button on an old run or during a run: hidden on the page, and 409 from the server if sent. Tests in Tasks 4 and 6.

---

### Task 1: The rule in the model and the diff

**Files:**
- Modify: `smoker-core/src/main/java/smoker/core/model/IgnoreRules.java`
- Create: `smoker-core/src/main/java/smoker/core/model/FieldRule.java`
- Modify: `smoker-core/src/main/java/smoker/core/diff/SnapshotDiff.java`
- Test: `smoker-core/src/test/java/smoker/core/model/IgnoreRulesTest.java`, `smoker-core/src/test/java/smoker/core/diff/SnapshotDiffTest.java`, `smoker-core/src/test/java/smoker/core/io/JsonTest.java`, `smoker-agent/src/test/java/smoker/agent/RecorderToolbarTest.java`

**Interfaces:**
- Produces: `public final class FieldRule { public String path; public List<String> attributes = new ArrayList<String>(); }`
- Produces: `IgnoreRules.fields` (`public List<FieldRule> fields = new ArrayList<FieldRule>();`), `public boolean ignoresAttribute(String path, String attr)`, `public static final List<String> KNOWN_ATTRIBUTES` (the 11 names, unmodifiable), `public static String exactPathRegex(String path)`.

- [ ] **Step 1: Write the failing tests**

`IgnoreRulesTest`:
- `aFieldRuleIgnoresItsAttributeOnAMatchingPathOnly`: rule `{path "@SettingsDialog\\.modelField$", attributes [text]}`; `ignoresAttribute("[Settings]/#@SettingsDialog.modelField", "text")` true; same path with `"enabled"` false; `"[Settings]/#@SettingsDialog.other"` with `"text"` false.
- `theGlobalListStillIgnoresEverywhere`: `attributes [itemCount]`, no fields; `ignoresAttribute("[A]/#x", "itemCount")` true.
- `nullListsCountAsEmpty`: `fields = null`; a rule with `attributes = null`; `path = null`; no exception, false.
- `exactPathRegexMatchesThatPathOnly`: `exactPathRegex("[Settings]/#@SettingsDialog.modelField")` equals `^\[Settings\]/#@SettingsDialog\.modelField$`; it matches (with `find`) that path and does not match `[Settings]/#@SettingsDialogXmodelField` or `[Settings]/#@SettingsDialog.modelField2`. Also a path with `$`, `(`, `*`, `+`, `?`, `{`, `|`, `^`, `\` matches itself only.

`SnapshotDiffTest`:
- `aFieldRuleSkipsTheTextButNotEnabledOfThatNode`: expected node `[S]/#f` text `""` enabled true; actual text `"m"` enabled false; rule `{#f$, [text]}`; result is exactly `["CHANGED [S]/#f .enabled: expected=true actual=false"]`.
- `aFieldRuleDoesNotHideMissingOrUnexpected`: rule `{#f$, [text, visible, enabled]}`; expected has `[S]/#f`, actual has `[S]/#g` only and the rule path matches only `#f`: result has `MISSING [S]/#f`; a second case with actual extra `[S]/#f2` and rule `#f2$`: result has `UNEXPECTED [S]/#f2`.
- `aFieldRuleForItemsAndCellsSkipsCountsAndElements`: items `[a,b]` vs `[a,c,d]` and cells of different size; rule `{#t$, [items, cells]}`: no line for that node; same input without the rule gives the `.items`, `.items[1]` and `.cells` lines.
- `noFieldsGivesTheOldResult`: an existing fixture diff gives the same list with `fields` empty.

`JsonTest`:
- `aScenarioWithFieldsReadsAndWritesBackWithoutLoss`: read a scenario text with `"fields": [{"path": "#f$", "attributes": ["text"]}]`, write it, read again: one rule, same path and attributes.
- `aScenarioWithoutFieldsHasAnEmptyList`: old text without `fields` gives `ignore.fields` empty, not null.

`RecorderToolbarTest`:
- `thePreviewSkipsAnAttributeOfAFieldRule`: `previewLines(previous, current, rules, null)` with a text change on `#f` and a rule `{#f$, [text]}` gives no line for `#f`.

- [ ] **Step 2: Run the tests to see them fail**

Run: `mvn -B -q -pl smoker-core test -Dtest='IgnoreRulesTest,SnapshotDiffTest,JsonTest'`
Expected: compile errors (`FieldRule`, `ignoresAttribute(String,String)`, `exactPathRegex` not defined).

- [ ] **Step 3: Implement**

- `FieldRule` as in Interfaces (Gson reads it; no constructor logic).
- `IgnoreRules.ignoresAttribute(path, attr)`: true when the global list has `attr`, else when a rule with a non-null `path` matches `path` with `find` and its `attributes` contains `attr`. Cache the compiled patterns in a transient list, as `pathPatterns` does today; build the cache from `fields` at the first call. Keep `ignoresAttribute(String)` for callers that have no path.
- `exactPathRegex`: `"^" + each char escaped with a backslash when it is one of \ ^ $ . | ? * + ( ) [ ] { } + "$"`. Not `Pattern.quote`.
- `SnapshotDiff.compareAttr`, `compareItems`, `compareCells`: pass the node path and call `rules.ignoresAttribute(path, attr)` (for items and cells the attribute is `items` or `cells`).

- [ ] **Step 4: Run the tests to see them pass**

Run: `mvn -B -q -pl smoker-core,smoker-agent -am test -Dtest='IgnoreRulesTest,SnapshotDiffTest,JsonTest,RecorderToolbarTest' -DfailIfNoTests=false -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add smoker-core smoker-agent/src/test
git commit -m "F-35: ignore.fields in IgnoreRules and SnapshotDiff (R-78)"
```

---

### Task 2: The check of `ignore.fields`

**Files:**
- Modify: `smoker-core/src/main/java/smoker/core/io/ScenarioCheck.java` (`checkIgnore`, near line 170)
- Test: `smoker-core/src/test/java/smoker/core/io/ScenarioCheckTest.java`

**Interfaces:**
- Consumes: `IgnoreRules.KNOWN_ATTRIBUTES` (Task 1).
- Produces: problems with the fields and texts of the spec, section 7.

- [ ] **Step 1: Write the failing tests**

One test per row of spec section 7, each asserting the exact `field` and text of the problem:
- `fieldsNotAList`: `"fields": {}` gives `ignore.fields` / `the entry must be a list`.
- `fieldsEntryNotAnObject`: `"fields": ["x"]` gives `ignore.fields[0]` / `the entry must be an object with path and attributes`.
- `fieldsPathMissingOrEmpty`: `{"attributes":["text"]}` and `{"path":"","attributes":["text"]}` give `ignore.fields[0].path` / `the entry must be a text`.
- `fieldsPathNotARegex`: `{"path":"(","attributes":["text"]}` gives `ignore.fields[0].path` / `the entry is not a valid regular expression`.
- `fieldsAttributesMissingOrEmpty`: `{"path":"#f$"}` and `{"path":"#f$","attributes":[]}` give `ignore.fields[0].attributes` / `the entry must be a list of attribute names`.
- `fieldsUnknownAttribute`: `{"path":"#f$","attributes":["text","colour"]}` gives `ignore.fields[0].attributes[1]` / `the attribute colour is not known`.
- `aValidRuleGivesNoProblem` and `anUnknownNameInIgnoreAttributesIsStillAccepted`: `"attributes": ["colour"]` (old list) gives no problem.

- [ ] **Step 2: Run the tests to see them fail**

Run: `mvn -B -q -pl smoker-core test -Dtest=ScenarioCheckTest`
Expected: the new tests FAIL (no problem reported).

- [ ] **Step 3: Implement the check of `fields` in `checkIgnore`**, after the loop of `paths` and `valuePatterns`, with the helpers `text` and `regexOk` that exist there. A JSON `null` for `fields` gives no problem.

- [ ] **Step 4: Run the tests to see them pass**

Run: `mvn -B -q -pl smoker-core test -Dtest=ScenarioCheckTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add smoker-core
git commit -m "F-35: ScenarioCheck checks ignore.fields (R-78)"
```

---

### Task 3: `fields` in the scenario data and the editor save of the server

**Files:**
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionData.java` (class `Ignore` near line 243, the copy near line 867)
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionScenarioEdit.java` only if a test below fails (the merge near line 192 already keeps unknown fields and adds an `ignore` object when the file has none)
- Test: `smoker-cli/src/test/java/smoker/cli/SessionDataTest.java`, `smoker-cli/src/test/java/smoker/cli/SessionScenarioEditTest.java`

**Interfaces:**
- Consumes: `IgnoreRules.fields`, `FieldRule` (Task 1).
- Produces: the scenario detail JSON has `ignore.fields`: a list of `{path, attributes}`, `[]` when absent. The UI (Task 5) reads it.

- [ ] **Step 1: Write the failing tests**

- `SessionDataTest.theScenarioDetailHasTheFieldRules`: a scenario with one rule gives `ignore.fields` with that `path` and `attributes`; a scenario without gives `[]`.
- `SessionScenarioEditTest.aSaveWritesFieldsAndKeepsTheOtherIgnoreLists`: save with `scenario.ignore = {paths:[], attributes:["itemCount"], valuePatterns:[], fields:[{path:"#f$", attributes:["text"]}]}` writes the four lists.
- `SessionScenarioEditTest.anEmptiedFieldsListIsWrittenAsAnEmptyList`: a file with one rule, save with `fields: []`: the file has `"fields": []`.
- `SessionScenarioEditTest.aSaveCreatesTheIgnoreObject`: a file without `ignore`, save with `ignore.fields` one rule: the file has an `ignore` object with that rule.
- `SessionScenarioEditTest.aBadFieldRuleGives400WithItsField`: `fields: [{path:"(", attributes:["text"]}]` gives the refusal of the check with field `ignore.fields[0].path` and writes nothing.

- [ ] **Step 2: Run the tests to see them fail**

Run: `mvn -B -q -pl smoker-cli -am test -Dtest='SessionDataTest,SessionScenarioEditTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: `theScenarioDetailHasTheFieldRules` FAILS; note which save tests pass already.

- [ ] **Step 3: Implement** the `fields` list in `SessionData.Ignore` (a list of a small class with `path` and `attributes`, copied from the model with null-safe lists). Change `SessionScenarioEdit` only for a failing save test.

- [ ] **Step 4: Run the tests to see them pass** (same command). Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add smoker-cli
git commit -m "F-35: ignore.fields in the scenario data and the editor save (R-78)"
```

---

### Task 4: The request `POST .../runs/{runId}/scenarios/{key}/ignore`

**Files:**
- Create: `smoker-cli/src/main/java/smoker/cli/SessionIgnore.java`
- Modify: `smoker-cli/src/main/java/smoker/cli/SessionApprove.java` (extract the stale-run checks of `load`, lines 230-255)
- Modify: `smoker-cli/src/main/java/smoker/cli/UiApi.java` (route near line 355, handler near line 361)
- Test: `smoker-cli/src/test/java/smoker/cli/SessionIgnoreTest.java` (new), `smoker-cli/src/test/java/smoker/cli/UiApiTest.java`, `smoker-cli/src/test/java/smoker/cli/SessionApproveTest.java` (must still pass unchanged)

**Interfaces:**
- Consumes: `IgnoreRules.exactPathRegex`, `IgnoreRules.KNOWN_ATTRIBUTES` (Task 1); `ScenarioCheck` (Task 2); `SessionWrite.noRun`, `SessionWrite.noRecording`; `SessionUndo.begin(sessionId, SessionUndo.scenarioSlot(key), ...)`, `SessionUndo.scenarioFiles(s, key)`, `Pending.commit()`; `Json.writeAtomic`.
- Produces: `static String SessionApprove.staleReason(SessionFile s, String runId, String key, String area, SessionData.Reads reads)` — null, or the reason with the prefix `<area>: ` for: no scenario file for the key, no result of the run for the scenario, `a newer run of this scenario exists (<id>)`, `the scenario changed after this run. Run the session again.` `load` calls it with `"approve"`; approve texts do not change.
- Produces: `static Result SessionIgnore.add(SessionFile s, String sessionId, String runId, String key, String path, String attribute, SessionUndo undo, UiRuns runs) throws IOException`, `Result { boolean added; String path; String attribute; }`. Throws `IllegalArgumentException` (400, with a field) for a bad body, `SessionWrite.Refused` (409) for a refusal.
- Produces: HTTP `200 {"added": bool, "path": "<regex>", "attribute": "<attr>"}`; 400 `{"error": ..., "field": "path"|"attribute"}`; 404 unknown session; 409 refusals.

- [ ] **Step 1: Write the failing tests** (`SessionIgnoreTest`, with the run fixtures of `SessionApproveTest`)

- `aNewRuleIsAppended`: the scenario of a finished run, path `[Settings]/#@SettingsDialog.modelField`, attribute `text`: `added` true; the file has `fields` `[{path: "^\[Settings\]/#@SettingsDialog\.modelField$", attributes: ["text"]}]`; the other fields and the steps of the file are unchanged.
- `aSecondAttributeJoinsTheSameRule`: then `enabled`: one entry with `["text","enabled"]`.
- `aRuleThatExistsWritesNothing`: `text` again: `added` false; the file bytes are unchanged; no undo slot change.
- `itemsAndCellsMapToTheWholeAttribute`: `items[3]` and `items` give `items`; `cells[2][1]` and `cells[0]` give `cells`.
- `anUnknownAttributeGives400`: `colour` gives `IllegalArgumentException` with field `attribute`; an empty `path` gives field `path`.
- `aFileWithoutIgnoreGetsTheObject`: no `ignore` (and a second case `"ignore": null`): the file gets `ignore` with `paths`, `attributes`, `valuePatterns` empty and the rule in `fields`.
- `refusedDuringARunAndARecording`: 409 `ignore: a run of this session is in progress` and the recording text of `SessionWrite.recordingText("ignore")`.
- `refusedForANewerRunAndAChangedScenario`: 409 `ignore: a newer run of this scenario exists (<id>)` and `ignore: the scenario changed after this run. Run the session again.`
- `theUndoPutsTheBytesBack`: after `add`, `undo.undo(sessionId, scenarioSlot(key), scenarioFiles(s, key))` gives the old bytes.

`UiApiTest`:
- `ignoreRequestAddsARuleAndNeedsTheToken`: `POST /api/v1/sessions/<id>/runs/<run>/scenarios/<key>/ignore` with the token and own `Origin` gives 200 and `added` true; without the token 401; a body without `attribute` 400 with `field` `attribute`.

- [ ] **Step 2: Run the tests to see them fail**

Run: `mvn -B -q -pl smoker-cli -am test -Dtest='SessionIgnoreTest,UiApiTest,SessionApproveTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compile errors for `SessionIgnore`.

- [ ] **Step 3: Implement**

- `staleReason` in `SessionApprove`: move the checks; `load` keeps the run-in-progress and recording refusals and then calls `staleReason(..., "approve", reads)`.
- `SessionIgnore.add`, in this order: map and check `attribute` (400); check `path` not empty (400); `SessionWrite.noRun` and `noRecording` with area `ignore`; `staleReason` with area `ignore` (409); read the file tree; find or append the rule (exact `path` text equal to `exactPathRegex(path)`); if nothing changes return `added` false without a write; check the new tree with `ScenarioCheck`; `undo.begin(..., "ignore", "ignored <attribute> of <last path part after />", scenarioFiles)`, `Json.writeAtomic`, `pending.commit()`.
- `UiApi`: route `ignore` for `n == 7 && r.get(4).equals("scenarios") && r.get(6).equals("ignore")`, method `POST`, in the same write group as `approve` (token, `Origin`, the session lock of writes).

- [ ] **Step 4: Run the tests to see them pass** (same command). Expected: PASS, and `SessionApproveTest` unchanged.

- [ ] **Step 5: Commit**

```bash
git add smoker-cli
git commit -m "F-35: request to ignore one attribute from a run difference (R-79)"
```

---

### Task 5: The editor field and the view of the rules

**Files:**
- Create: `smoker-ui/src/main/frontend/src/lib/fieldRules.ts`, `smoker-ui/src/main/frontend/src/lib/fieldRules.test.ts`
- Modify: `smoker-ui/src/main/frontend/src/types.ts` (`IgnoreLists`, the scenario `ignore` type near line 106)
- Modify: `smoker-ui/src/main/frontend/src/lib/scenarioEdit.ts` (draft, `splitAll`, the save body)
- Modify: `smoker-ui/src/main/frontend/src/pages/ScenarioEditPanels.tsx` (`IGNORE` near line 41 and the fields near line 569)
- Modify: `smoker-ui/src/main/frontend/src/pages/ScenarioPanels.tsx` (`ScenarioFacts` near line 123)
- Test: the existing Vitest files of these pages and `scenarioEdit` get the new cases

**Interfaces:**
- Consumes: scenario detail `ignore.fields` (Task 3).
- Produces: `type FieldRule = { path: string; attributes: string[] }`; `IgnoreLists` gets `fields: FieldRule[]`; `formatFieldRules(rules: FieldRule[]): string`; `parseFieldRules(text: string): { rules: FieldRule[]; problem?: { line: number; text: string } }`.

- [ ] **Step 1: Write the failing tests**

`fieldRules.test.ts`:
- `text @SettingsDialog\.modelField$` parses to one rule `{path: "@SettingsDialog\\.modelField$", attributes: ["text"]}`.
- `text,enabled  [A] b c$` gives attributes `["text","enabled"]` and path `[A] b c$` (the regex keeps its inner spaces; extra spaces after the names are dropped).
- Empty lines and leading or trailing spaces are dropped.
- A line without a space (`text`) gives `problem` `{line: 1, text: 'Write the attributes, a space, then the path regex.'}`.
- Two lines with the same path stay two rules; `formatFieldRules(parseFieldRules(t).rules)` equals the trimmed input lines joined with `\n`.

Page tests:
- The edit tab shows the field `Ignored attributes of a component` with the hint of the Global Constraints; a changed text sends `ignore.fields`; an unchanged one sends no `ignore`; an emptied text sends `fields: []`; a line without a space shows the problem at the field and sends nothing.
- `ScenarioFacts` shows `Ignored attributes of a component` with one line per rule in the line syntax when the list is not empty, and no row when it is empty.

- [ ] **Step 2: Run the tests to see them fail**

Run: `(cd smoker-ui/src/main/frontend && npx vitest run src/lib/fieldRules.test.ts src/lib/scenarioEdit.test.ts src/pages)`
Expected: FAIL (module and field missing).

- [ ] **Step 3: Implement** `fieldRules.ts`, the fourth list in the draft (as text, converted with `formatFieldRules` and `parseFieldRules`), the field in `IGNORE`, and the row in `ScenarioFacts`. The problem of the line blocks the save like the other field problems.

- [ ] **Step 4: Run the tests to see them pass**

Run: `(cd smoker-ui/src/main/frontend && npm run build)`
Expected: type check, Vitest and Vite build pass.

- [ ] **Step 5: Commit**

```bash
git add smoker-ui
git commit -m "F-35: editor field and view of ignore.fields (R-78)"
```

---

### Task 6: `Ignore this attribute` on the step page of a run

**Files:**
- Modify: `smoker-ui/src/main/frontend/src/api.ts` (beside `approveSteps`, line 116)
- Modify: `smoker-ui/src/main/frontend/src/components/StepDetail.tsx` (`Differences`, line 14)
- Modify: `smoker-ui/src/main/frontend/src/types.ts` (`IgnoreResult`)
- Test: `smoker-ui/src/main/frontend/src/components/StepDetail.test.tsx` (or the existing test of the step page)

**Interfaces:**
- Consumes: the request of Task 4; `parseDiffLine` (`lib/diffLine.ts`); `ApproveState` of the step.
- Produces: `ignoreAttribute(id: string, runId: string, key: string, path: string, attribute: string): Promise<IgnoreResult>`, `type IgnoreResult = { added: boolean; path: string; attribute: string }`.

- [ ] **Step 1: Write the failing tests**

- A `CHANGED` line that `parseDiffLine` splits shows the button `Ignore this attribute`; a `MISSING` and an `UNEXPECTED` line show none.
- The button is absent when `step.approve.state` is `refused` (older run, a run or a recording in progress).
- A click shows `Ignore text of #@SettingsDialog.modelField in all steps of this scenario?` for the path `[Settings]/#@SettingsDialog.modelField` (the part after the last `/`, spec 9.1) with `Ignore` and `Cancel`; `Cancel` closes it and sends nothing.
- `Ignore` sends `{path: "[Settings]/#@SettingsDialog.modelField", attribute: "text"}` and shows `Ignored. The next run does not compare it. You can take it back.`; the run status on the page does not change; the undo line of the scenario loads again (as after an approve).
- A 409 shows the server text without `ignore: ` at the row.
- The `.items[3]` line sends `attribute` `items[3]` (the server maps it).

- [ ] **Step 2: Run the tests to see them fail**

Run: `(cd smoker-ui/src/main/frontend && npx vitest run src/components/StepDetail.test.tsx)`
Expected: FAIL.

- [ ] **Step 3: Implement** the api function, then the button and its question in `Differences`, with the question and refusal patterns that the approve uses (focus to the question, back to the button after `Cancel`).

- [ ] **Step 4: Run the tests to see them pass**

Run: `(cd smoker-ui/src/main/frontend && npm run build)`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add smoker-ui
git commit -m "F-35: Ignore this attribute on the step page of a run (R-79)"
```

---

### Task 7: Integration test, documents, full verify

**Files:**
- Modify: `smoker-it/src/test/java/smoker/it/SelfTestIT.java` (`greetScenarioGivesNoGoldenThenPassThenFailAfterAChange`, after run3, line 149)
- Modify: `README.md` ("Scenario file" near line 1454, "Scenario editor" near line 926, the run step page in "Run workbench", "Editor requests" near line 830)
- Modify: `docs/development-plan.md` (F-35 row near line 64: closed with the fix; new rows R-78 and R-79 after R-77; a task list for F-35)
- Modify: `CLAUDE.md` (a state section for F-35; the `SelfTestIT` sentence for the new check; the read-first list with the spec, the plan and the check procedure)
- Create: `docs/f-35-windows-check.md` (owner check on `p2.product`)

- [ ] **Step 1: Write the IT check**

After run3 (`s002` FAIL with `CHANGED [#demo.frame]/#demo.lang .text`), add to a copy of the scenario the rule `{"path": "#demo\\.lang$", "attributes": ["text"]}` and run it with the same golden and input: `s002` PASS (and the scenario PASS if no other difference). The same copy with the rule removed gives `s002` FAIL with that line again.

- [ ] **Step 2: Run the IT check alone**

Run: `mvn -B -q verify -pl smoker-it -am -Dit.test='SelfTestIT#greetScenarioGivesNoGoldenThenPassThenFailAfterAChange' -DskipUnitTests`
(If the project has no `-DskipUnitTests`, run `mvn -B verify -pl smoker-it -am -Dit.test=...`.)
Expected: PASS.

- [ ] **Step 3: Write the documents**

README: the `fields` list in the example and its rules (spec sections 6 and 7); the editor field and its line syntax; the button on the step page; the request with its body, answers and refusal texts (spec section 9.2). `docs/f-35-windows-check.md`: on `p2.product`, (1) replace the path rule of `walk` with `{"path": "@SettingsDialog\\.modelField$", "attributes": ["text"]}` in the editor, run: PASS; (2) change the model setting in the product, run: PASS; (3) on a FAIL difference of another field, click `Ignore this attribute`, run again: PASS, then `Take back`. State lines in `CLAUDE.md` and the plan with the test counts of Step 4.

- [ ] **Step 4: Full verify**

Run: `mvn -B verify` then `mvn -B verify -Plocale-tr` (foreground, one at a time).
Expected: both pass. Write the counts per module into `CLAUDE.md`.

- [ ] **Step 5: Commit**

```bash
git add smoker-it README.md docs CLAUDE.md
git commit -m "F-35: IT check, README, plan, state and Windows check procedure (R-78, R-79)"
```
