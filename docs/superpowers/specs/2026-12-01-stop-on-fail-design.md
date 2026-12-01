# stopOnFail: stop a scenario at the first FAIL — short design

Date: 2026-12-01. Status: approved by the owner on 2026-12-01. Requirement: R-58.
Source: replay of a recording on `p2.product` (2026-12-01). All 23 steps ran after the first `FAIL`, also `Set default` and `Save`.

## 1. Intent

A `FAIL` step shows that the application is not in the expected state. Today the player continues, so that one run shows
all differences and one `approve` covers all steps (F-21). For an application that saves settings or controls hardware,
the steps that remain can do harm. The owner of such an application can switch this off.

## 2. Goals and limits

- With the key `stopOnFail`, no step runs after a step with the status `FAIL` (decision of the owner, 2026-12-01).
- The default is `false`. Then a run does the same as now.
- The result says that the scenario stopped, and how many steps did not run.
- `NO_GOLDEN` does not stop a scenario. A first run goes through all steps.
- It is not an undo. The actions up to the `FAIL` step, with the action of that step, ran already.
- No change of the recorder, the scenario file, the golden file or the status rules.

## 3. Approaches

| | Approach | For | Against |
|---|---|---|---|
| A | Key of the agent, set in `agentConfig` of the suite, or with `run --stopOnFail true` | One setting for each product. It covers each scenario, also a new one. An older agent that does not know the key refuses to start (`AgentConfig`, unknown key). | Not possible for one scenario only |
| B | Field of the scenario file | Set for each scenario | Easy to forget in a new recording. An older agent ignores an unknown field without a message, and the protection is gone. Format change. |
| C | A and B | Most flexible | A rule for which one wins. No known need. |

Recommended: **A**. The risk belongs to the product, and a protection must not be easy to lose.

## 4. Behavior

1. **Agent.** `AgentConfig` gets `stopOnFail` (`true` or `false`, default `false`). Another value stops the agent at its
   start: a typing error must not switch the protection off.
2. **Player.** In the step loop of `Player.play`: after `addStep`, when the key is set and the status is `FAIL`, the loop ends.
   `FAIL` is a difference, a log hit or a `WAIT_FOR` timeout. `HANG` and `ERROR` stop the scenario already, also without the key.
   The startup and the reset scenario stop already at a status that is not `PASS`.
3. **Result.** The scenario status stays `FAIL`. Steps that did not run are not in `run-result.json`, as after `ERROR` today.
   When at least one step did not run, `warnings` gets `stopOnFail: stopped at s003, 5 step(s) did not run`.
   The console, `report.html`, `job-result.json` and the scenario page of the UI show warnings today. They need no change.
   `junit.xml` shows no warnings. The failed step is in it.
4. **Suite file.** `stopOnFail` is a permitted `agentConfig` key, a JSON boolean. A session uses its suite, so a run from the UI uses it too.
5. **Command line.** `run --stopOnFail true|false`, passed as the other keys. Another value gives exit code 2.
   Without a value, the CLI parser gives `true` (the safe side; corrected at the implementation).
   With `--suite` or `--session`, the rule for the other agent options applies.

## 5. Effects to know

- **`approve` needs more rounds.** It takes the steps that ran and keeps the goldens of the others (code of `Main.approve`).
  After a wanted change of the UI, each run stops at the next changed step. Switch the key off for such a run, if this is safe.
- **The retry of a suite repeats steps.** A scenario that fails in a shared JVM runs again in a new JVM, from s001. The steps before
  the `FAIL` step, for example a `Save`, act two times. The `reset` commands run between. I propose no change of the retry.
- **Two places have no check.** A step without a golden, and the step before a `WAIT_FOR` (no snapshot). A log hit still counts there.
- **Wrong golden.** The check is only as good as the golden. It cannot see a state that the snapshot does not hold.

## 6. Tests

| Test | Expected |
|---|---|
| `PlayerTest`, key set, s001 with a wrong golden, three steps | s001 `FAIL`; s002 and s003 did not act; scenario `FAIL`; the warning with 2 steps |
| The same without the key | three steps ran, no warning |
| Key set, no goldens | three steps `NO_GOLDEN`, no warning |
| Key set, `FAIL` in the last step | no warning |
| Key set, log hit; key set, `WAIT_FOR` timeout | the loop ends |
| `AgentConfig`, `SuiteFile`, `Main` | `true` and `false` accepted, other values refused |
| `SelfTestIT` with the demo, `run --stopOnFail true` | exit code 1, warning in `report.html`, the goldens of the later steps stay after `approve` |

Then `mvn -B verify` and `mvn -B verify -Plocale-tr`. Documents: `README.md` (agent keys, suite file, "Statuses", "A replay acts on
the application"), `docs/architecture.md`, `docs/development-plan.md` (R-58), `CLAUDE.md`.

## 7. Calls of the author (correct them if wrong)

1. Approach A.
2. A warning, not a new status and no list of `not run` steps. I said earlier that the remaining steps show `not run`; a warning
   needs no change of the formats, the reports and the UI.
3. `FAIL` of the last step gives no warning: nothing was left out.
4. The retry stays.
