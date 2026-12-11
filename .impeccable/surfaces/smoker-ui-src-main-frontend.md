---
version: 1
slug: "smoker-ui-src-main-frontend"
primary_target: "smoker-ui/src/main/frontend"
related_targets: []
---

# Surface: s.smoker web UI (all pages of `smoker-ui`)

Mode: Operate. A local tool UI: session workplace, run workbench, scenario workbench, record page, and the pages Home, Names and Settings.
Audience: developers and testers of a Swing application. Windows, the browser on the second monitor, the application under test on the first.
Task: find a failure, start a run, edit and approve a scenario, record a scenario.
Constraints: functions, the API contract and the server rules of WP-10 to WP-13 stay. CSP `default-src 'self'`: fonts are `woff2` files in the build, no CDN, no `data:` URI, no inline style in `index.html`. Plain CSS with variables. A theme switch with three values: System (the default, follows the setting of the PC), Dark and Light (owner, 2026-12-05). Correct from 480 px. Contrast 4.5:1 for text and 3:1 for marks. No password on a page.
Chosen on the decision page on 2026-12-05 after five hands. The owner kept Check Print, Test Record, Maintenance Manual and Safety Signs on the way ("liked developer console and safety signs a lot"), saw The Railway Timetable of `t.timeline`, and chose Developer Console (confirmed in the chat the same day). The chosen sketch is `.impeccable/mocks/decision/console-5.html`.

## Direction contract

THESIS: The UI is a console of panels that stay: scenarios, steps and the detail are on the screen together, and a failure is the first thing that is lit. It refuses the drill-down of one page for each level in an 880 px column, and the grid of soft cards.

OWN-WORLD: Graphite ground (`#1b1d21`) with panels divided by one-pixel seams (`#2e3238`) and one step of elevation (`#262a30`) for the selection. No shadow on a panel, no card, radius 4 px on controls only. Colour carries state and nothing else: red `#f2777a` failed, amber `#ffcc66` no golden and caution, green `#99cc99` passed, blue `#6699cc` for the one primary action and the edge of the selection. Passed rows are dim; failed rows keep full ink. Each status also has a shape, raised from Safety Signs: a square with a cross for failed, a triangle for caution, a dot for passed, a ring for not run. Compact sans (Onest) for names and prose; mono (Azeret Mono) for ids, locators, values and each figure; panel heads in small tracked capitals. The light theme keeps the seams, the roles and the shapes on a paper-grey ground with darker state colours for contrast; the world is dark-first. A switch in the top bar sets System, Dark or Light.

STORY: The user opens a run and sees at once what failed and where. One key or one click goes to the next failure. The difference, the log hit and the approve are in the same view as the list. Each action that writes (approve, save, baseline, undo) stands alone with space around it and says that the user can take it back.

FIRST VIEWPORT: Top bar 44 px: wordmark, navigation, then session and run facts in mono, the theme switch, then `Run all`. Below it three panels with 36 px heads. Scenarios, 300 px: the verdict count at 22 px, then the scenarios, failures first. Steps, 420 px: the steps of the selected scenario with duration or status at the right. Detail, flexible: the rows of the difference with golden and run as `-` and `+` lines, the strip of the last 20 runs, and `Approve` alone at the bottom. Under 760 px the panels stack by priority: detail, steps, scenarios.

FORM: Developer Console, the dealt challenger `digital-design-canon-dark-first-developer-console` (verdict competitive), which the owner chose in hand 5 in place of the assigned direction; seed:554d42d3906f0867.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
