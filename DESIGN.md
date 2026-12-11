---
name: s.smoker web UI
description: A local console of panels for the runs, scenarios and recordings of a Swing smoke tester.
colors:
  graphite-ground: "#1b1d21"
  graphite-raised: "#22252a"
  graphite-selection: "#262a30"
  graphite-seam: "#2e3238"
  graphite-border: "#717882"
  console-ink: "#e6e8eb"
  console-ink-2: "#9aa1ab"
  signal-fail: "#f2777a"
  signal-warn: "#ffcc66"
  signal-pass: "#99cc99"
  console-accent: "#6699cc"
  on-accent: "#14161a"
  paper-ground: "#f2f3f1"
  paper-raised: "#fafaf9"
  paper-selection: "#e4e7ea"
  paper-seam: "#d0d4d7"
  paper-border: "#7d848c"
  paper-ink: "#1b1d21"
  paper-ink-2: "#565d66"
  paper-fail: "#b3262b"
  paper-warn: "#855400"
  paper-pass: "#2a6e3f"
  paper-accent: "#245a9c"
  paper-on-accent: "#ffffff"
typography:
  verdict:
    fontFamily: "Onest Variable, system-ui, sans-serif"
    fontSize: "1.375rem"
    fontWeight: 600
    lineHeight: 1.2
  title:
    fontFamily: "Onest Variable, system-ui, sans-serif"
    fontSize: "1rem"
    fontWeight: 600
    lineHeight: 1.3
  body:
    fontFamily: "Onest Variable, system-ui, sans-serif"
    fontSize: "0.84375rem"
    fontWeight: 400
    lineHeight: 1.5
    fontFeature: "tnum"
  second:
    fontFamily: "Onest Variable, system-ui, sans-serif"
    fontSize: "0.8125rem"
    fontWeight: 400
    lineHeight: 1.5
  mono:
    fontFamily: "Azeret Mono Variable, ui-monospace, monospace"
    fontSize: "0.75rem"
    fontWeight: 400
    lineHeight: 1.5
  label:
    fontFamily: "Onest Variable, system-ui, sans-serif"
    fontSize: "0.6875rem"
    fontWeight: 600
    letterSpacing: "0.12em"
rounded:
  control: "4px"
spacing:
  sp-1: "4px"
  sp-2: "8px"
  sp-3: "12px"
  sp-4: "16px"
  sp-5: "20px"
components:
  button:
    backgroundColor: "{colors.graphite-raised}"
    textColor: "{colors.console-ink}"
    typography: "{typography.second}"
    rounded: "{rounded.control}"
    padding: "0 12px"
    height: "30px"
  button-hover:
    backgroundColor: "{colors.graphite-selection}"
  button-primary:
    backgroundColor: "{colors.console-accent}"
    textColor: "{colors.on-accent}"
    typography: "{typography.second}"
    rounded: "{rounded.control}"
    padding: "0 12px"
    height: "30px"
  button-danger:
    backgroundColor: "{colors.signal-fail}"
    textColor: "{colors.graphite-ground}"
    rounded: "{rounded.control}"
    padding: "0 12px"
    height: "30px"
  button-small:
    typography: "{typography.mono}"
    padding: "0 8px"
    height: "24px"
  button-disabled:
    backgroundColor: "{colors.graphite-raised}"
    textColor: "{colors.console-ink-2}"
  field:
    backgroundColor: "{colors.graphite-raised}"
    textColor: "{colors.console-ink}"
    rounded: "{rounded.control}"
    padding: "8px 12px"
  panel-head:
    backgroundColor: "{colors.graphite-raised}"
    textColor: "{colors.console-ink-2}"
    typography: "{typography.label}"
    padding: "0 16px"
    height: "36px"
  row:
    textColor: "{colors.console-ink}"
    typography: "{typography.body}"
    padding: "0 16px"
    height: "32px"
  row-selected:
    backgroundColor: "{colors.graphite-selection}"
  top-bar:
    backgroundColor: "{colors.graphite-ground}"
    padding: "7px 16px"
    height: "44px"
---

# Design System: s.smoker web UI

## Overview

**Creative North Star: "The Developer Console"**

The UI is a console of panels that stay on the screen. Scenarios, steps and the detail stand side by side, and a failure is the first thing that is lit. The ground is graphite. One-pixel seams divide the panels and the rows. The selection is one step lighter than the ground. There is no card, no drop shadow and no tinted box.

Colour carries state. Red is failed, amber is caution and no golden, green is passed. Blue marks the one primary action, the edge of the selected row, the focus ring and the mark `Running`. Each status also has a shape, so a status reads without colour. Names and sentences are in a compact sans (Onest). Ids, locators, values, times, counts and paths are in mono (Azeret Mono). Panel heads and fact labels are small tracked capitals.

The world is dark first. The light theme keeps the seams, the roles and the shapes on a paper-grey ground, with darker state colours for contrast. A switch in the top bar sets System (the default), Dark or Light. The density is high: rows of 32 px, buttons of 30 px, body text of 13.5 px.

**Key Characteristics:**
- Panels that scroll alone, side by side, divided by 1 px seams.
- Colour only for state; a shape for each status.
- Sans for names and prose, mono for data.
- One primary button in each state of a view.
- Flat: depth is a step of tone, never a shadow.

## Colors

A graphite ground with three signal colours and one cool accent. The tokens are CSS variables in `tokens.css`; the dark set is the default.

### Primary
- **Console Blue** (`--accent`, dark `console-accent`, light `paper-accent`): the primary action of a view, the 2 px left edge of the selected row, the 2 px focus ring, the underline of the selected tab, the pending line at the top of the page, and the mark `Running`. Text on it uses **On Accent** (`--on-accent`).

### Secondary
- **Signal Red** (`--fail`): failed, error and hang marks, the value of the run in a difference (`+` line), failed cells of the history strip, field errors, the border of a question that deletes, and the fill of a danger button.
- **Signal Amber** (`--warn`): the no-golden triangle, caution alerts, a stale live count, the tag of a warning.
- **Signal Green** (`--pass`): the passed dot and the check of `Saved.` and `Approved`.

### Neutral
- **Graphite Ground** (`--bg`): the page, the top bar, the sticky head of a table.
- **Graphite Raised** (`--raised`): panel heads, buttons, fields, menus, questions, the step form.
- **Graphite Selection** (`--sel`): the selected row, row hover, a selected segment, skeleton bars, code and text boxes.
- **Graphite Seam** (`--seam`): the 1 px rules between panels, rows, fact rows and tabs; the border of a disabled button.
- **Graphite Border** (`--border`): the 1 px border of a button, a field, a menu and a segmented group; passed cells of the history strip.
- **Console Ink** (`--ink`): text, links, a failed row.
- **Console Ink 2** (`--ink-2`): second text, labels, a passed or quiet row, idle marks.

### Named Rules
**The State Colour Rule.** `--fail`, `--warn` and `--pass` show a status, an error or a write that deletes. No decoration uses them.

**The Quiet Pass Rule.** A passed row is dim (`--ink-2`). A failed row keeps full ink, and its value is red.

**The One Accent Rule.** Blue is for the primary action, the selection edge, the focus ring and `Running`. A link is `--ink` with a 1 px underline (2 px on hover), not blue.

Measured contrast (Chromium, WP-16 Task 13): the lowest text is 5.12:1 (dark) and 5.24:1 (light); the lowest non-text mark is 3.24:1 (dark) and 3.05:1 (light); the focus ring is 4.80:1 or more.

## Typography

**Display Font:** none. The largest text is the verdict count.
**Body Font:** Onest Variable, weights 400 to 600 (with system-ui, sans-serif)
**Label/Mono Font:** Azeret Mono Variable, weights 400 to 500 (with ui-monospace, monospace)

**Character:** A compact, plain sans for names and sentences beside a wide mono for each piece of data. Both are self-hosted `woff2` files (subsets latin and latin-ext); the page loads no font from the network.

### Hierarchy
- **Verdict** (600, 1.375rem, 1.2): the count of the worst status at the top of the scenario panel, in its state colour.
- **Title** (600, 1rem, 1.3): the wordmark and the title of a section of a detail. Sentence case.
- **Body** (400, 0.84375rem, 1.5): names, sentences, row text. Tabular figures on the whole page.
- **Second** (400, 0.8125rem): row values, hints, counts, buttons (weight 500), the message line.
- **Mono** (400, 0.75rem): ids, locators, actions, values, times, counts, paths, the run count in the top bar, small buttons.
- **Label** (600, 0.6875rem, letter-spacing 0.12em, uppercase): panel heads, group rows, fact labels, table heads, the labels of a difference.

### Named Rules
**The Data Is Mono Rule.** An id, a locator, a value, a time, a count or a path is mono. A name or a sentence is never mono.

**The Six Sizes Rule.** The page uses the six sizes above and no other.

**The Key As Written Rule.** A fact label that is data (a key of a JSON file) is mono, in its own case, not in capitals.

## Layout

The frame is a top bar of 44 px and a main area that fills the window. At 760 px and wider each panel body scrolls alone and the window does not scroll. Below 760 px the panels stack and the window scrolls. The page has no horizontal scroll from 480 px.

- **Run and scenario workbench:** three panels, 300 px (scenarios), 420 px (steps), flexible (detail). From 760 px to 1099 px the scenario panel is the first row over both columns, at most 40 % high (N-6), in the run workbench and in the scenario workbench. Below 760 px the order is detail, steps, scenarios.
- **Session workplace:** 360 px (needs action), flexible (last run), 320 px (runs). Below 1100 px the run list is a second row; below 760 px the last run comes first.
- **Record page:** a state line of 36 px (the visible title `Recording` in the title size and the scenario name in mono, a seam, then the phase), then the step panel (flexible) beside a side panel of 420 px (320 px below 1100 px).
- **Home, Settings, New session, Names:** panels one under the other; from 1100 px a form panel of 640 px with the facts beside it.
- **Heights:** top bar 44 px, panel head 36 px, row 32 px (34 px in a scenario list), button and field 30 px, small button 24 px, Names row 40 px.
- **Space:** the steps 4, 8, 12, 16 and 20 px. Panel content has 16 px side padding; a detail tab body and fact rows have 20 px. Known single uses off the scale: the 10 px gap of a row and of an alert row, the 9 px block padding of a fact row, the 6 px, 3 px and 2 px block padding of the state line and of the panel heads (2 px keeps a head with a 30 px button and its seam at 36 px), the 6 px top margin of a ring mark in an alert row, the 2 px side margin of a dot or ring mark (it centres an 8 px mark in the 12 px column of the marks), the 7 px block padding of the top bar below 760 px (it keeps the bar at 44 px with a 30 px button), the 30 px minimum height of a Connect row (the height of `.buildselect__select` and of a small button), the 12rem maximum height of the Connect process list (about six rows, then it scrolls), the 3 px underline offset of a link, and the 3 px radius of a `kbd` hint. They align text with the marks; use them for nothing else.
- **Breakpoints:** 1100 px, 760 px and 640 px.

## Elevation & Depth

The system is flat. Depth is a step of tone: ground, raised (panel heads, controls, menus), selection. No element has a drop shadow. The two `box-shadow` values in the build are inset strokes: the 2 px accent edge of the selected row and the 1 px outline of an empty history cell. A menu and the stop question float over the page with a border and the raised fill only.

### Named Rules
**The Seam Rule.** Panels and rows are divided by 1 px seams. No panel has a shadow. No element is a card.

**The Mark Not Box Rule.** An alert is a row with a status mark and seams above and below, not a tinted box.

## Shapes

Corners are square except on controls. Buttons, fields, segmented groups, menus, questions, text boxes and skeleton bars have a 4 px radius. Panels, rows, the history strip and the square marks have no radius. Borders are 1 px; the selection edge, the tab underline, the focus ring and the pending line are 2 px.

The status marks are a closed set of five shapes:
- **Dot** (8 px, `--pass`): passed.
- **Square with a cross** (12 px, `--fail`): failed, error, hang.
- **Triangle** (12 px, `--warn`): no golden; also the mark of a caution alert.
- **Ring** (8 px, `--ink-2`; `--accent` and a 1.2 s pulse for `Running`): no result, not run, waiting, running.
- **Square outline** (12 px, `--ink-2`): stopped.

An 8 px mark sits in a 12 px cell, so the text after it lines up. A mark always has its status word in the row or as its accessible name.

Icons are one drawn set of 16 x 16 px, 1.75 px stroke, round caps and joins. An icon sits beside a word and is hidden from a screen reader.

## Components

### Buttons
- **Shape:** 4 px radius, 1 px `--border`, 30 px high, 12 px side padding, second size, weight 500.
- **Default:** `--raised` fill, `--ink` text; hover `--sel`. Transition 160 ms ease-out.
- **Primary:** `--accent` fill and border, `--on-accent` text, weight 600; hover mixes 14 % of `--ink` into the accent. One primary in each state of a view. `Run all` in the top bar is primary on the session workplace only.
- **Danger:** `--fail` fill, `--bg` text. Only for a write that deletes.
- **Small:** 24 px high, 8 px padding, mono size. **Icon:** 24 px square.
- **Disabled:** `--raised` fill, `--ink-2` text, `--seam` border.
- **Focus:** a 2 px `--accent` outline, offset 2 px (inset 2 px inside a row or a segment).

### Segmented control
- **Style:** one 1 px `--border` box with a 4 px radius; segments 28 px high, `--seam` dividers, `--ink-2` text.
- **State:** the current or checked segment has `--sel` and `--ink`. The theme switch uses three icon segments of 30 px.

### Tabs
- **Style:** text tabs with 20 px gaps over a seam, weight 500, `--ink-2`.
- **State:** the selected tab is `--ink`, weight 600, with a 2 px `--accent` underline.

### Panels
- **Head:** 36 px, `--raised`, a seam below; a label in capitals at the left, a count or actions at the right. With large text or a long label it grows: its items and its label wrap. The count follows the label with no break before it, so it stays on the line of the last word. A head of a panel before the `h1` of the page is a label, not a heading; the panel stays a region with its name.
- **Body:** scrolls alone. A seam divides two panels.

### Row list
- **Row:** mark, id in mono (`--ink-2`), name, value at the right in the second size. Hover `--sel`.
- **Selected:** `--sel` and a 2 px `--accent` edge at the left.
- **Failed:** the value is `--fail`. **Quiet:** name and id in `--ink-2`.

### Fact rows
- **Style:** a label column of 140 px in capitals (120 px in the fold `Run details`), the value beside it, a seam below. Below 640 px the label goes above the value.

### Difference
- **Style:** the path in mono, then `-` and the expected value in `--ink`, `+` and the run value in `--fail`. The sign is text, so the lines read without colour.

### History strip
- **Style:** up to 20 cells, newest at the right, 2 px gaps, each cell 24 px wide or less. Each cell is a link with an accessible name and a target of 24 px height; its bar is drawn at the bottom of the target. Passed: an 8 px bar in `--border`. Failed: a 16 px bar in `--fail`. No golden or no result: an 8 px `--border` outline.

### Inputs / Fields
- **Style:** `--raised` fill, 1 px `--border`, 4 px radius, 8 px by 12 px padding. Mono fields for locators and values.
- **Hover:** the border becomes `--ink`. **Focus:** the 2 px accent ring.
- **Error:** the border is `--fail` and `aria-invalid` is set; the error text below is `--fail` in the second size with the error mark.

### Questions
- **Ask:** an inline question in the panel, not a modal dialog: `--raised` fill, 1 px `--border`, 4 px radius, the question in weight 600.
- **Confirm (deletes):** the same, with a 1 px `--fail` border.

### Navigation
- **Top bar:** 44 px, `--bg`, a seam below: the wordmark (title size, 600), the navigation as a segmented control, the session menu, the theme switch, the run control at the right. When the parts do not fit, the run control goes to a second line. Below 760 px the navigation becomes a menu button.
- **Menu:** `--raised`, 1 px `--border`, 4 px radius, items 30 px high, hover `--sel`; the current item is weight 600.

### Write line
- A button that writes (approve, save, baseline, undo, delete) stands alone with 20 px padding and a seam above, and with a second text that says what it writes and that the user can take it back.

## Do's and Don'ts

### Do:
- **Do** take each colour, size, space step and radius from `tokens.css`.
- **Do** give each status its shape and its word; use the five marks of `StatusMark.tsx`.
- **Do** put a 1 px seam (`--seam`) between panels and rows, and keep panel bodies scrolling alone at 760 px and wider.
- **Do** set ids, locators, values, times, counts and paths in mono.
- **Do** keep one primary button in each state of a view.
- **Do** show a link as `--ink` with an underline.
- **Do** stop each transition and the pulse when the user asks for reduced motion.
- **Do** give each state that is drawn as a background (the selected row, the current or checked item of a group, the selected tab, the bars of the history strip) a `forced-colors: active` rule with the system colours `Highlight`, `HighlightText` and `CanvasText`: a Windows contrast theme removes backgrounds and shadows.
- **Do** keep a row list (`RowList`) one Tab stop: the arrow keys, Home and End move inside it, and a button of a row stays in the Tab order.

### Don't:
- **Don't** put a drop shadow on a panel, a row or a menu, and don't make a card.
- **Don't** use `--fail`, `--warn` or `--pass` for decoration.
- **Don't** colour a link with `--accent`.
- **Don't** put an alert in a tinted box; use a row with a mark and seams.
- **Don't** add a sixth status shape or a mark without its status word.
- **Don't** set a name or a sentence in mono.
- **Don't** use a modal dialog for a question; ask inline in the panel.
- **Don't** load a font or an asset from the network.
