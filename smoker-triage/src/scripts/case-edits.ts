import type { ChildProcess } from 'node:child_process';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import type { Klass } from '../answer.js';

/** One text change of a file below smoker-demo/src/main/java. `find` must occur exactly once. */
export interface Edit { file: string; find: string; replace: string }
/** One Git commit of the case. The first line of `message` is the subject. */
export interface Commit { message: string; edits: Edit[] }
/**
 * One run of the session. `jvmArgs` go into the app command. `before`: the script starts a simulator
 * (`simulator-up`) or not (`simulator-down`) before the run. `approveAfter`: approve each scenario
 * with NO_GOLDEN after the run. `env`: more environment variables of the run command (not in the suite file), for example
 * JAVA_TOOL_OPTIONS for a setting of the machine.
 */
export interface RunSpec {
  jvmArgs?: string[]; env?: Record<string, string>; before?: 'simulator-up' | 'simulator-down'; approveAfter?: boolean;
}
/**
 * One evaluation case. `scenarios`: a path relative to the repository root (copied with its golden file, if any)
 * or `gen:<name>` (a scenario of GENERATED). `runs`: all runs; the last one runs after the change commits
 * (with `change` null the noise commits come before the first run, so all runs use one build).
 * `untilHistory`: the letters that the history must hold at least, with the last letter as the status of the last run;
 * the script repeats the last run until the history has them (at most 15 runs).
 * `folder`: the neutral folder name of the case (c01 to c08). The descriptive `id` is only here and in expected.json
 * (field `name`), never in the session, source or input folder of the case: the model must not read the class from a name.
 * `simulatorBefore`: the suite has a `before` command that sends PING to the simulator; the last run must fail with `not run:`.
 */
export interface CaseSpec {
  id: string; folder: string; expected: { class: Klass; keyFiles: string[] }; scenarios: string[];
  base: Edit[]; noise: Commit[]; change: Commit | null; runs: RunSpec[]; buildToken?: boolean; untilHistory?: string;
  simulatorBefore?: boolean;
}

const APP = 'smoker/demo/DemoApp.java';

export function applyEdit(text: string, e: Edit): string {
  // A Git checkout on Windows can give the source CRLF line ends; the edits are written with LF.
  const eol = (s: string): string => (text.includes('\r\n') ? s.replace(/\r?\n/g, '\r\n') : s);
  const find = eol(e.find);
  const n = text.split(find).length - 1;
  if (n !== 1) throw new Error(`edit of ${e.file}: the text occurs ${n} times, not 1: ${e.find.slice(0, 80)}`);
  const i = text.indexOf(find);
  return text.slice(0, i) + eol(e.replace) + text.slice(i + find.length);
}

/** Replaces each machine path with /work/<name>; <name> is the last part of the path ("home" for the home folder). */
export function scrub(text: string, machinePaths: string[]): string {
  const home = os.homedir();
  const sorted = [...new Set(machinePaths.filter((p) => p.length > 1))].sort((a, b) => b.length - a.length);
  let out = text;
  for (const p of sorted) {
    const name = p === home ? 'home' : path.basename(p);
    out = out.split(p).join(`/work/${name}`);
  }
  return out;
}

/**
 * The user name and the host name of this machine: a case file must not hold them. The short host name
 * (before the first dot) counts too, except for an IP address, whose first part is only a number.
 */
export function machineNames(user: string = os.userInfo().username, host: string = os.hostname()): string[] {
  const out = [user, host];
  if (net.isIP(host) === 0 && host.includes('.')) out.push(host.split('.')[0]);
  return [...new Set(out.filter((n) => n.length >= 2))];
}

/** Stops only the given child process, by its handle: SIGTERM, then SIGKILL after graceMs; waits for its exit. */
export async function stopChild(child: ChildProcess, graceMs = 5000): Promise<void> {
  const done = () => child.exitCode !== null || child.signalCode !== null;
  if (done()) return;
  const ended = new Promise((r) => child.once('exit', r));
  child.kill('SIGTERM');
  await Promise.race([ended, new Promise((r) => setTimeout(r, graceMs))]);
  if (done()) return;
  child.kill('SIGKILL');
  await ended;
}

/** All orders of n commits; with `lastIsChange`, the commit n-1 (the change) is never first. */
export function orders(n: number, lastIsChange: boolean): number[][] {
  const out: number[][] = [];
  const perm = (rest: number[], acc: number[]) => {
    if (rest.length === 0) { out.push(acc); return; }
    for (const r of rest) perm(rest.filter((x) => x !== r), [...acc, r]);
  };
  perm([...Array(n).keys()], []);
  return lastIsChange ? out.filter((o) => o[0] !== n - 1) : out;
}

// Noise commits: no relation to any failure of the cases.
const NOISE_NOTES: Commit = {
  message: 'Explain the notes panel in its Javadoc',
  edits: [{
    file: 'demo/notes/NotesPanel.java',
    find: ' * Demo panel for the automatic names (WP-09). Its components are in private fields and have no name.\n',
    replace: ' * Demo panel for the automatic names (WP-09). Its components are in private fields and have no name.\n'
      + ' * The panel keeps no note: the label shows the last saved text only.\n',
  }],
};
const NOISE_SIM: Commit = {
  message: 'Simulator prints how to end it',
  edits: [{
    file: 'smoker/demo/DemoSimulator.java',
    find: '        System.out.println("simulator listening on 127.0.0.1:" + port);\n',
    replace: '        System.out.println("simulator listening on 127.0.0.1:" + port);\n'
      + '        System.out.println("simulator: send QUIT to end the process");\n',
  }],
};
const NOISE_FORMATTER: Commit = {
  message: 'Rename a local variable in PilotFormatter',
  edits: [
    { file: 'smoker/demo/PilotFormatter.java', find: 'StringWriter sw = new StringWriter();', replace: 'StringWriter trace = new StringWriter();' },
    { file: 'smoker/demo/PilotFormatter.java', find: 'printStackTrace(new PrintWriter(sw));', replace: 'printStackTrace(new PrintWriter(trace));' },
    { file: 'smoker/demo/PilotFormatter.java', find: 'sb.append(sw.toString()', replace: 'sb.append(trace.toString()' },
  ],
};
const NOISE_INPUT: Commit = {
  message: 'Say in DemoInput that the file is read from its end',
  edits: [{
    file: 'smoker/demo/DemoInput.java',
    find: ' * A daemon thread reads the file every 100 ms.',
    replace: ' * A daemon thread reads the file every 100 ms, from the last read position.',
  }],
};
const NOISE_ABOUT_COMMENT: Commit = {
  message: 'Comment on the About dialog',
  edits: [{
    file: APP,
    find: '        JMenuItem about = new JMenuItem("About");\n',
    replace: '        // The About dialog is modal: ENTER closes it.\n        JMenuItem about = new JMenuItem("About");\n',
  }],
};

/** Scenarios that the cases make (the name is also the file name without .json). */
export const GENERATED: Record<string, unknown> = {
  total: {
    schemaVersion: 2, name: 'total',
    description: 'Edit the quantities of the items table. The label demo.total shows the sum of the column Qty. Needs -Ddemo.recorderPanel=true.',
    startupTimeoutMs: 30000, quietMs: 300, stepTimeoutMs: 10000,
    ignore: { paths: [], attributes: [], valuePatterns: [] },
    steps: [
      { id: 's001', name: 'select Main.java', action: { type: 'SELECT', locator: { name: 'demo.tree' }, path: ['Root', 'src', 'Main.java'] } },
      { id: 's002', name: 'quantity 7', group: 'Table', action: { type: 'SET_CELL', locator: { name: 'demo.items' }, row: 0, column: 'Qty', value: '7' } },
      { id: 's003', name: 'nut quantity 4', action: { type: 'SET_CELL', locator: { name: 'demo.items' }, row: 1, column: 'Qty', value: '4' } },
      { id: 's004', name: 'nut done', action: { type: 'SET_CELL', locator: { name: 'demo.items' }, row: 1, column: 'Done', value: 'true' } },
    ],
  },
  names: {
    schemaVersion: 2, name: 'names',
    description: 'Greet a name, then greet with an empty name: the result asks for a name. Then greet another name.',
    startupTimeoutMs: 30000, quietMs: 300, stepTimeoutMs: 10000,
    ignore: { paths: [], attributes: [], valuePatterns: [] },
    steps: [
      { id: 's001', name: 'enter name', action: { type: 'SET_TEXT', locator: { name: 'demo.name' }, value: 'Kerem' } },
      { id: 's002', name: 'greet', action: { type: 'CLICK', locator: { name: 'demo.greet' } } },
      { id: 's003', name: 'clear name', action: { type: 'SET_TEXT', locator: { name: 'demo.name' }, value: '' } },
      { id: 's004', name: 'greet with empty name', action: { type: 'CLICK', locator: { name: 'demo.greet' } } },
      { id: 's005', name: 'enter second name', action: { type: 'SET_TEXT', locator: { name: 'demo.name' }, value: 'Ada' } },
      { id: 's006', name: 'greet again', action: { type: 'CLICK', locator: { name: 'demo.greet' } } },
    ],
  },
};

const RECORDER = ['-Ddemo.recorderPanel=true'];
// env-locale: the suite is the same in each run. The language comes from the machine (JAVA_TOOL_OPTIONS), not from the suite.
const LOCALE_PANEL = ['-Ddemo.localePanel=true', '-Duser.timezone=UTC'];
const EN = { JAVA_TOOL_OPTIONS: '-Duser.language=en -Duser.country=US' };
const TR = { JAVA_TOOL_OPTIONS: '-Duser.language=tr -Duser.country=TR' };

export const CASES: CaseSpec[] = [
  {
    id: 'bug-total',
    folder: 'c02',
    expected: { class: 'REAL_BUG', keyFiles: ['DemoApp.java', 'run-result.json'] },
    scenarios: ['gen:total'],
    base: [],
    noise: [NOISE_NOTES, NOISE_FORMATTER],
    change: {
      message: 'Tidy the table model\n\nMove the quantity read into a helper. No change of behavior.',
      edits: [
        {
          file: APP,
          find: '                for (int r = 0; r < items.getRowCount(); r++) sum += ((Integer) items.getValueAt(r, 1)).intValue();\n',
          replace: '                final int last = items.getRowCount() - 1;\n'
            + '                for (int r = 0; r < last; r++) sum += qty(items, r);\n',
        },
        {
          file: APP,
          find: '    private static JPanel logPanel() {\n',
          replace: '    private static int qty(DefaultTableModel m, int row) {\n'
            + '        return ((Integer) m.getValueAt(row, 1)).intValue();\n    }\n\n'
            + '    private static JPanel logPanel() {\n',
        },
      ],
    },
    runs: [{ jvmArgs: RECORDER, approveAfter: true }, { jvmArgs: RECORDER }, { jvmArgs: RECORDER }],
  },
  {
    id: 'bug-exception',
    folder: 'c05',
    expected: { class: 'REAL_BUG', keyFiles: ['DemoApp.java', 'demo.log', 'run-result.json'] },
    scenarios: ['gen:names'],
    // Base: the greet handler logs an error with its trace and shows it in a dialog (a safety net that the base never uses).
    base: [
      {
        file: APP,
        find: '                    LOG.log(Level.SEVERE, "greet called with empty name");\n',
        replace: '                    LOG.info("greet called with empty name");\n',
      },
      {
        file: APP,
        find: '            public void actionPerformed(ActionEvent e) {\n                String n = name.getText().trim();\n',
        replace: '            public void actionPerformed(ActionEvent e) {\n'
          + '                try {\n'
          + '                    greet();\n'
          + '                } catch (RuntimeException ex) {\n'
          + '                    LOG.log(Level.SEVERE, "greet failed", ex);\n'
          + '                    JOptionPane.showMessageDialog(f, "Greet failed: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);\n'
          + '                }\n'
          + '            }\n\n'
          + '            private void greet() {\n'
          + '                String n = name.getText().trim();\n',
      },
    ],
    noise: [NOISE_SIM, NOISE_NOTES, NOISE_ABOUT_COMMENT],
    change: {
      message: 'Simplify greet\n\nThe name always starts with a capital letter; the old empty-name branch is not needed.',
      edits: [{
        file: APP,
        find: '                String n = name.getText().trim();\n'
          + '                if (n.isEmpty()) {\n'
          + '                    LOG.info("greet called with empty name");\n'
          + '                    result.setText("name required");\n'
          + '                    return;\n'
          + '                }\n',
        replace: '                String n = name.getText().trim();\n'
          + '                n = n.substring(0, 1).toUpperCase(Locale.ROOT) + n.substring(1);\n',
      }],
    },
    runs: [{ approveAfter: true }, {}, {}],
  },
  {
    id: 'golden-label',
    folder: 'c01',
    expected: { class: 'GOLDEN_OUTDATED', keyFiles: ['changes.log', 'DemoApp.java'] },
    scenarios: ['smoker-demo/scenarios/greet.json'],
    base: [],
    noise: [NOISE_FORMATTER, NOISE_SIM],
    change: {
      message: 'Greet button reads Say hello\n\nThe product team asked for a friendlier label of the greet button.',
      edits: [{ file: APP, find: 'JButton greet = new JButton("Greet");', replace: 'JButton greet = new JButton("Say hello");' }],
    },
    runs: [{ approveAfter: true }, {}, {}],
  },
  {
    id: 'golden-new-component',
    folder: 'c07',
    expected: { class: 'GOLDEN_OUTDATED', keyFiles: ['changes.log', 'DemoApp.java'] },
    scenarios: ['smoker-demo/scenarios/greet.json'],
    base: [],
    noise: [NOISE_INPUT, NOISE_NOTES],
    change: {
      message: 'Add the Clear button\n\nThe query row gets a Clear button that empties the name field and the result.',
      edits: [{
        file: APP,
        find: '        queryRow.add(answer);\n',
        replace: '        queryRow.add(answer);\n'
          + '        JButton clear = new JButton("Clear");\n'
          + '        clear.setName("demo.clear");\n'
          + '        clear.addActionListener(new ActionListener() {\n'
          + '            @Override\n'
          + '            public void actionPerformed(ActionEvent e) {\n'
          + '                name.setText("");\n'
          + '                result.setText("\\u2026");\n'
          + '            }\n'
          + '        });\n'
          + '        queryRow.add(clear);\n',
      }],
    },
    runs: [{ approveAfter: true }, {}, {}],
  },
  {
    id: 'flaky-timeout',
    folder: 'c08',
    expected: { class: 'FLAKY', keyFiles: ['run-result.json', 'case.md'] },
    scenarios: ['smoker-demo/scenarios/wait.json'],
    base: [{
      file: APP,
      find: 'try { Thread.sleep(QUERY_DELAY_MS); }',
      replace: 'try { Thread.sleep(8000 + new java.util.Random().nextInt(4000)); }',
    }],
    noise: [NOISE_NOTES, NOISE_SIM, NOISE_FORMATTER],
    change: null,
    runs: [{ approveAfter: true }, {}],
    buildToken: true,
    untilHistory: 'PPFF',
  },
  {
    id: 'flaky-volatile',
    folder: 'c04',
    expected: { class: 'FLAKY', keyFiles: ['run-result.json'] },
    scenarios: ['smoker-demo/scenarios/greet.json'],
    base: [{
      file: APP,
      find: '        top.add(result);\n',
      replace: '        top.add(result);\n'
        + '        JLabel session = new JLabel("session " + (1000 + new java.util.Random().nextInt(9000)));\n'
        + '        session.setName("demo.session");\n'
        + '        top.add(session);\n',
    }],
    noise: [NOISE_INPUT, NOISE_FORMATTER],
    change: null,
    runs: [{ approveAfter: true }, {}, {}, {}],
    buildToken: true,
  },
  {
    id: 'env-before',
    folder: 'c06',
    expected: { class: 'ENVIRONMENT', keyFiles: ['before-1.log', 'suite-result.json'] },
    scenarios: ['smoker-demo/scenarios/greet.json'],
    base: [],
    noise: [NOISE_NOTES, NOISE_ABOUT_COMMENT],
    change: null,
    runs: [{ before: 'simulator-up', approveAfter: true }, { before: 'simulator-up' }, { before: 'simulator-down' }],
    simulatorBefore: true,
  },
  {
    id: 'env-locale',
    folder: 'c03',
    expected: { class: 'ENVIRONMENT', keyFiles: ['job-result.json', 'case.md'] },
    scenarios: ['smoker-demo/scenarios-locale/locale.json'],
    base: [],
    noise: [NOISE_NOTES, NOISE_INPUT, NOISE_SIM],
    change: null,
    runs: [{ jvmArgs: LOCALE_PANEL, env: EN, approveAfter: true }, { jvmArgs: LOCALE_PANEL, env: EN }, { jvmArgs: LOCALE_PANEL, env: TR }],
  },
];

/** The session name of each case: neutral, as the folder name. */
export const SESSION_NAME = 'demo';

/**
 * The words that no file of a case below session, source or input may hold, and no prompt of a case:
 * the descriptive case ids and the class names (spec anti-goal: the model must not read the answer from a name).
 */
export function revealingWords(): string[] {
  return [...CASES.map((c) => c.id), 'REAL_BUG', 'FLAKY', 'GOLDEN_OUTDATED', 'ENVIRONMENT', 'UNCLEAR'];
}
