# WP-17 triage experiment: home round report

Date: 2026-12-14. Branch `wp-17-triage-agent`, head 060e3cb. Claude Agent SDK 0.3.346. Model `claude-sonnet-5-5`. Node.js v26.13.1, macOS.
Design: `docs/superpowers/specs/2026-12-13-wp-17-triage-agent-design.md` (success criterion: section 7). Plan: Task 11.

## 1. How the round ran

- Login: the Claude subscription of the owner (the Claude Code login on this Mac), not `ANTHROPIC_API_KEY`. No `ANTHROPIC_*` variable was set.
  The endpoint line was `triage: model endpoint: the public API (ANTHROPIC_BASE_URL is not set)`.
- Data: the 8 demo cases `smoker-triage/cases/c01` to `c08` only. No company source went to the API.
- Commands (from `smoker-triage`, out folders in the scratchpad):
  `node dist/cli.js eval --mode single --model claude-sonnet-5-5 --repeat 3 --out <folder>`, then the same with `--mode agent`.
- Before the round: one call in each mode on `c01` (`--repeat 1`).
- Cost: the column "cost (USD)" is the estimate of the SDK (`total_cost_usd`). The subscription charged no money. The sum is 0.75 USD (single) and 0.95 USD (agent).
- Columns "turns", "seconds" and "cost (USD)" are the sums of the 3 repeats of a case.

## 2. Change after the first call

The first single call gave `model: error_max_turns` with `maxTurns: 1` (2 turns, no class).
The SDK gives the structured output through a tool call, and that call needs a second turn.
Commit 060e3cb sets `maxTurns: 2` for `single`. The single mode still has no read tool. The next call gave the right class.
The system prompt did not change after the first evaluation (design section 9).

## 3. Results

### single (one model turn, no tool)

| case | name | expected | classes of the repeats | right | key file named | verified | turns | seconds | cost (USD) |
|---|---|---|---|---|---|---|---|---|---|
| c01 | golden-label | GOLDEN_OUTDATED | GOLDEN_OUTDATED, GOLDEN_OUTDATED, GOLDEN_OUTDATED | yes | 3/3 | 8/8 | 9 | 31.0 | 0.10 |
| c02 | bug-total | REAL_BUG | REAL_BUG, REAL_BUG, REAL_BUG | yes | 0/3 | 9/9 | 7 | 37.0 | 0.10 |
| c03 | env-locale | ENVIRONMENT | ENVIRONMENT, ENVIRONMENT, ENVIRONMENT | yes | 3/3 | 8/8 | 10 | 35.5 | 0.09 |
| c04 | flaky-volatile | FLAKY | FLAKY, FLAKY, FLAKY | yes | 0/3 | 11/11 | 8 | 29.0 | 0.10 |
| c05 | bug-exception | REAL_BUG | REAL_BUG, REAL_BUG, REAL_BUG | yes | 0/3 | 8/12 | 7 | 51.8 | 0.14 |
| c06 | env-before | ENVIRONMENT | ENVIRONMENT, ENVIRONMENT, ENVIRONMENT | yes | 0/3 | 11/11 | 8 | 23.5 | 0.06 |
| c07 | golden-new-component | GOLDEN_OUTDATED | GOLDEN_OUTDATED, GOLDEN_OUTDATED, GOLDEN_OUTDATED | yes | 3/3 | 6/6 | 9 | 27.2 | 0.09 |
| c08 | flaky-timeout | FLAKY | FLAKY, FLAKY, FLAKY | yes | 3/3 | 7/7 | 8 | 24.1 | 0.07 |

Right cases: 8 of 8. REAL_BUG answered as GOLDEN_OUTDATED: 0 repeat(s). Verified evidence: 94.4 %.

### agent (Read, Grep, Glob in the three roots)

| case | name | expected | classes of the repeats | right | key file named | verified | turns | seconds | cost (USD) |
|---|---|---|---|---|---|---|---|---|---|
| c01 | golden-label | GOLDEN_OUTDATED | GOLDEN_OUTDATED, GOLDEN_OUTDATED, GOLDEN_OUTDATED | yes | 3/3 | 6/6 | 19 | 31.1 | 0.13 |
| c02 | bug-total | REAL_BUG | REAL_BUG, REAL_BUG, REAL_BUG | yes | 2/3 | 8/8 | 25 | 38.4 | 0.14 |
| c03 | env-locale | ENVIRONMENT | ENVIRONMENT, ENVIRONMENT, ENVIRONMENT | yes | 3/3 | 7/8 | 17 | 35.7 | 0.10 |
| c04 | flaky-volatile | FLAKY | FLAKY, FLAKY, FLAKY | yes | 0/3 | 6/6 | 15 | 31.0 | 0.11 |
| c05 | bug-exception | REAL_BUG | REAL_BUG, REAL_BUG, REAL_BUG | yes | 2/3 | 8/11 | 24 | 47.6 | 0.17 |
| c06 | env-before | ENVIRONMENT | ENVIRONMENT, ENVIRONMENT, ENVIRONMENT | yes | 3/3 | 6/6 | 15 | 23.7 | 0.07 |
| c07 | golden-new-component | GOLDEN_OUTDATED | GOLDEN_OUTDATED, GOLDEN_OUTDATED, GOLDEN_OUTDATED | yes | 3/3 | 8/8 | 19 | 36.3 | 0.12 |
| c08 | flaky-timeout | FLAKY | FLAKY, FLAKY, FLAKY | yes | 2/3 | 7/7 | 20 | 36.0 | 0.11 |

Right cases: 8 of 8. REAL_BUG answered as GOLDEN_OUTDATED: 0 repeat(s). Verified evidence: 93.3 %.

### Summary

| | single | agent |
|---|---|---|
| Right cases (section 7) | 8 of 8 | 8 of 8 |
| Right repeats | 24 of 24 | 24 of 24 |
| `REAL_BUG` repeat as `GOLDEN_OUTDATED` | 0 | 0 |
| Verified evidence entries | 68 of 72 (94.4 %) | 56 of 60 (93.3 %) |
| Repeats that name a key file | 12 of 24 | 18 of 24 |
| Time of the round | 4 min 22 s | 4 min 43 s |
| Estimated cost of the round | 0.75 USD | 0.95 USD |

"Key file named" is not a part of "right" (design section 7.5).

## 4. Success criterion (design section 7)

1. `agent`: 6 or more of 8 cases right. 8 of 8: pass.
2. No `REAL_BUG` repeat gives `GOLDEN_OUTDATED`, in each mode. 0 in each mode: pass.
3. `agent`: 90 % or more of the evidence entries verified. 93.3 % (single 94.4 %): pass.
4. The owner checks one `REAL_BUG` report and one `GOLDEN_OUTDATED` report, each in under 2 minutes: open. The two reports are in section 7.
5. Conclusion (below): done.

## 5. Conclusion

`agent` is right in no case where `single` is wrong, so one call is sufficient on these 8 demo cases.

Notes on the conclusion:
- The demo cases are easy for one call: the case file and `changes.diff` hold the decisive line of each case. A case where the decisive line is only in the source (not in the diff) can separate the two modes. The 8 cases have no such case.
- The agent names a key file more often (18 against 12 repeats). The key files of `c02`, `c04`, `c05` and `c06` are files of the session folder or the source (`run-result.json`, `DemoApp.java`, `before-1.log`, `suite-result.json`). `single` cannot read them and named none of them; `agent` named one in 7 of 12 repeats.
- The agent costs about 1.3 times the estimate of `single` and takes about the same time.
- Each class of the 24 repeats was the same in a case, in each mode.

## 6. Checks of the sandbox in this round

- Each case file under `smoker-triage/cases` had the same SHA-1 before and after the agent round (`shasum` of all files).
- No new session file of the SDK child came into `~/.claude/projects/` (`persistSession: false`). Only the files of two open Claude Code sessions changed.
- The tool wrote only under `--out`.
- Not known: whether a real call tried a path outside the three roots. The tool keeps no log of the hook decisions.

## 7. Reports for the owner check (criterion 4)

Copies of `triage.md` of the agent round, repeat 1. Time the read of each.

### REAL_BUG (`c02`)

#### Triage of run 20261213-200927

##### total — FAIL (3 failed steps)
Class:  REAL_BUG (confidence high)
Cause:  The commit "Tidy the table model" says "No change of behavior", but the loop in DemoApp's tableChanged now stops at rowCount-1 (`r < last`, where last = rowCount-1). The last row is left out of the sum, so the total is wrong. Step s002 shows 7 instead of 10. Steps s003 and s004 show 7 instead of 11. The earlier run passed, so the goldens are right.
Action: fix — In smoker/demo/DemoApp.java tableChanged, loop over all rows (r < items.getRowCount()) so the last row is counted. Then rerun scenario total.
Steps:
- s002 FAIL (SET_CELL demo.items): total expected 10, actual 7: the last row is missing from the sum
- s003 FAIL (SET_CELL demo.items): total expected 11, actual 7: the last row is missing from the sum
- s004 FAIL (SET_CELL demo.items): total expected 11, actual 7: the last row is missing from the sum
Evidence:
1. source/smoker/demo/DemoApp.java:198
   > for (int r = 0; r < last; r++) sum += qty(items, r);
   The loop bound is rowCount-1, so the last row is skipped.
2. input/changes.log:13
   > No change of behavior.
   The commit claims no behavior change, so the lower total is not stated as intended.
Issue draft:
##### Total ignores the last table row

The commit "Tidy the table model" changed the loop in `DemoApp.tableChanged`. It now runs `r < items.getRowCount() - 1`, so the last row is not summed. The commit message says "No change of behavior".

Scenario `total` fails at three steps:
- s002: expected "total 10", actual "total 7".
- s003: expected "total 11", actual "total 7".
- s004: expected "total 11", actual "total 7".

Fix: iterate over all rows (`r < items.getRowCount()`).

### GOLDEN_OUTDATED (`c07`)

#### Triage of run 20261213-201045

##### greet — FAIL (5 failed steps)
Class:  GOLDEN_OUTDATED (confidence high)
Cause:  Every failed step shows one difference: an UNEXPECTED component #demo.clear. The commit "Add the Clear button" adds this button on purpose, and the diff shows the code. The golden does not have it yet.
Action: approve — Approve the new golden scenarios/greet.golden.json for steps s001-s005. The new component is demo.clear.
Steps:
- s001 FAIL (SET_TEXT demo.name): Only the new demo.clear button is unexpected.
- s002 FAIL (SELECT demo.lang): Only the new demo.clear button is unexpected.
- s003 FAIL (CLICK demo.greet): Only the new demo.clear button is unexpected.
- s004 FAIL (CLICK demo.menu.about): Only the new demo.clear button is unexpected.
- s005 FAIL (KEY): Only the new demo.clear button is unexpected.
Evidence:
1. input/changes.log:7
   > The query row gets a Clear button that empties the name field and the result.
   The commit states the Clear button as an intended change.
2. input/changes.diff:22
   > clear.setName("demo.clear");
   The code adds the component named demo.clear.
3. input/greet/case.md:38
   > UNEXPECTED [#demo.frame]/#demo.clear
   This is the only difference in each failed step.

Read times of the owner: not done yet.

## 8. Windows at home (2026-12-16)

Windows 11 at home (2026-12-16, head 691acf1, Node.js v26.13.1): `npm ci` from the public registry, the build, 191 tests pass and 1 is skipped (POSIX signals); `eval` with real calls gave the right class for `c01` (single and agent) and `c05` (agent), all quotes verified, no changed file in the clone.
The first run found 6 failed tests: 5 test defects (symbolic links need an extra right, a `/` in a path, no signals on Windows) and one defect of `make-cases` (an edit did not match a file with CRLF line ends). Commit 691acf1 corrects them.
PowerShell 5.1 shows `—` of `triage.md` as `â€”` unless `Get-Content -Encoding UTF8` reads it.

## 9. Not done and not tested

- Plan Task 11 step 3: one use by hand of `triage` on a new failed run with `--source` in Git and `--since`. Not done.
- The owner check of criterion 4. Not done.
- `ANTHROPIC_API_KEY` as the login, the gateway (`ANTHROPIC_BASE_URL`), the internal model, structured output through a gateway, Nexus as the package source, a product of real size: not tested.
- The work round (internal model through the gateway, the same commands): a task of the owner at work. Not tested.
