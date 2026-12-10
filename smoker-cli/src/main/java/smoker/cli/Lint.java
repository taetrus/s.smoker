package smoker.cli;

import smoker.core.io.Json;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.JobResult;
import smoker.core.model.LintEntry;
import smoker.core.model.LintFile;
import smoker.core.model.RunResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The lint command (WP-09): reads the lint entries of all runs and record sessions, and writes table, summary and
 * patch. A run writes them into {@code run-result.json}, a record session into {@code <scenario>.lint.json}.
 */
final class Lint {

    private Lint() {
    }

    /**
     * All entries of all run-result.json and lint files below the directory. One entry per {@link #joinKey}; the
     * first one wins, in the sorted order of the file paths.
     */
    static List<LintEntry> read(Path outDir) throws IOException {
        return load(outDir).entries;
    }

    /** The joined entries and the number of run-result.json and lint files found. */
    static final class Loaded {
        final List<LintEntry> entries = new ArrayList<LintEntry>();
        int files;
    }

    static Loaded load(Path outDir) throws IOException {
        return join(runResultAndLintFiles(outDir), false);
    }

    /**
     * The entries of a session (WP-10): first the {@code *.lint.json} files beside the scenario files of the suite,
     * then the files of the newest run folder that has a result, then the scenarios that it did not run from earlier
     * runs (F-38, see {@link #sessionFiles}). One entry for each {@link #joinKey}; the first wins.
     */
    static Loaded loadSession(SessionFile session) throws IOException {
        return join(sessionFiles(session), false);
    }

    /**
     * The files of {@link #loadSession}: the lint files beside the scenario files, the files of the newest run folder that
     * has a result, then (F-38) for each scenario of the suite that this run did not run (a run with {@code only}, or a
     * skip) the folder of the scenario in the newest earlier run that has a usable, not skipped result for it.
     */
    private static List<Path> sessionFiles(SessionFile session) throws IOException {
        List<Path> files = new ArrayList<Path>();
        for (Path scenario : session.scenarioFiles()) {
            Path lint = ScenarioFiles.lintPath(scenario);
            if (Files.isRegularFile(lint) && !files.contains(lint)) files.add(lint);
        }
        Set<String> keys = SessionData.keyedFiles(session).keySet();
        Set<String> covered = new HashSet<String>();
        boolean newest = true;
        List<Path> folders = SessionRuns.list(session.runs());
        for (int i = folders.size() - 1; i >= 0 && (newest || covered.size() < keys.size()); i--) {
            Path run = folders.get(i);
            if (!Files.isRegularFile(run.resolve(SessionRuns.RESULT))) continue;
            if (newest) files.addAll(runResultAndLintFiles(run));
            JobResult job = SessionData.readJob(run);
            if (job != null) {
                for (JobResult.Scenario js : job.scenarios) {
                    if (!SessionData.usableResult(js) || js.status == RunResult.Status.SKIPPED || !keys.contains(js.key) || !covered.add(js.key)) continue;
                    if (!newest && SessionData.singleName(js.dir) && Files.isDirectory(run.resolve(js.dir))) {
                        files.addAll(runResultAndLintFiles(run.resolve(js.dir)));
                    }
                }
            }
            newest = false;
        }
        return files;
    }

    /**
     * Like {@link #loadSession}, but a file that cannot be read stops the load (WP-12): a baseline must not be
     * written from a part of the data.
     *
     * @throws IOException for a lint file or run result that cannot be read
     */
    static Loaded loadSessionStrict(SessionFile session) throws IOException {
        return join(sessionFiles(session), true);
    }

    private static List<Path> runResultAndLintFiles(Path dir) throws IOException {
        Stream<Path> walk = Files.walk(dir);
        try {
            return walk.filter(new java.util.function.Predicate<Path>() {
                public boolean test(Path p) {
                    return Files.isRegularFile(p)
                            && ("run-result.json".equals(p.getFileName().toString()) || ScenarioFiles.isLintFile(p));
                }
            }).sorted().collect(Collectors.<Path>toList());
        } finally {
            walk.close();
        }
    }

    private static Loaded join(List<Path> files, boolean strict) throws IOException {
        Set<String> seen = new HashSet<String>();
        Loaded loaded = new Loaded();
        List<LintEntry> out = loaded.entries;
        loaded.files = files.size();
        for (Path f : files) {
            List<LintEntry> entries;
            try {
                entries = ScenarioFiles.isLintFile(f) ? lintOf(Json.read(f, LintFile.class)) : lintOf(Json.read(f, RunResult.class));
            } catch (Exception e) {
                if (strict) throw new IOException("lint: cannot read " + f + ": " + e.getMessage(), e);
                System.err.println("lint: cannot read " + f + ": " + e.getMessage());
                continue;
            }
            if (entries == null) continue;
            for (LintEntry e : entries) {
                if (seen.add(joinKey(e))) out.add(e);
            }
        }
        return loaded;
    }

    private static List<LintEntry> lintOf(RunResult r) {
        return r == null ? null : r.lint;
    }

    private static List<LintEntry> lintOf(LintFile l) {
        return l == null ? null : l.lint;
    }

    /**
     * The join key of an entry. A field is one line of code: one key per class and field, in all windows.
     * An entry without a field keeps its proposal in the key, so equal buttons that the agent suffixed
     * stay separate. An entry without a proposal keeps its window.
     */
    static String joinKey(LintEntry e) {
        if (e.field != null) return "field|" + e.runtimeClass + "|" + e.field;
        if (e.proposedName != null) return "text|" + e.runtimeClass + "|" + e.type + "|" + e.text + "|" + e.proposedName;
        return "none|" + e.window + "|" + e.runtimeClass + "|" + e.type + "|" + e.text;
    }

    /**
     * The identity of a result in a baseline (WP-07, R-41). It is narrower than {@link #joinKey}: it ignores the window
     * and the proposed name, so a change of the proposal rules or of a title makes no old result new.
     */
    static String baselineKey(LintEntry e) {
        if (e.field != null) return "field|" + e.runtimeClass + "|" + e.field;
        if (e.text != null && !e.text.isEmpty()) return "text|" + e.runtimeClass + "|" + e.type + "|" + e.text;
        return "none|" + e.runtimeClass + "|" + e.type;
    }

    static String table(List<LintEntry> entries) {
        List<LintEntry> sorted = new ArrayList<LintEntry>(entries);
        Collections.sort(sorted, new Comparator<LintEntry>() {
            public int compare(LintEntry a, LintEntry b) {
                int c = nullsLast(a.window, b.window);
                if (c == 0) c = nullsLast(simple(a.runtimeClass), simple(b.runtimeClass));
                if (c == 0) c = nullsLast(a.proposedName, b.proposedName);
                return c;
            }
        });
        List<String[]> rows = new ArrayList<String[]>();
        rows.add(new String[] {"window", "class", "field", "type", "text", "label", "automatic name", "proposed name",
                "source"});
        for (LintEntry e : sorted) {
            rows.add(new String[] {cell(e.window), cell(simple(e.runtimeClass)), cell(e.field), cell(e.type),
                    cell(e.text), cell(e.label), cell(e.autoName), cell(e.proposedName), cell(e.source)});
        }
        int cols = rows.get(0).length;
        int[] width = new int[cols];
        for (String[] r : rows) for (int i = 0; i < cols; i++) width[i] = Math.max(width[i], r[i].length());
        StringBuilder sb = new StringBuilder();
        for (String[] r : rows) {
            for (int i = 0; i < cols; i++) {
                if (i > 0) sb.append(" | ");
                sb.append(r[i]);
                if (i < cols - 1) for (int k = r[i].length(); k < width[i]; k++) sb.append(' ');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** The numbers of the summary line. */
    static final class Counts {
        int unnamed;
        int proposed;
        int fromFields;
        int fromText;
        int fromLabels;
        int autoNames;
    }

    static Counts counts(List<LintEntry> entries) {
        Counts c = new Counts();
        c.unnamed = entries.size();
        for (LintEntry e : entries) {
            if (e.proposedName != null) {
                if ("field".equals(e.source)) c.fromFields++;
                else if ("text".equals(e.source)) c.fromText++;
                else if ("label".equals(e.source)) c.fromLabels++;
            }
            if (e.autoName != null) c.autoNames++;
        }
        c.proposed = c.fromFields + c.fromText + c.fromLabels;
        return c;
    }

    static String summary(List<LintEntry> entries) {
        Counts c = counts(entries);
        int percent = c.unnamed == 0 ? 0 : 100 * c.proposed / c.unnamed;
        return c.unnamed + " unnamed interactive component(s), " + c.proposed + " with a proposed name (" + percent + " %: "
                + c.fromFields + " from fields, " + c.fromText + " from text, " + c.fromLabels + " from labels), "
                + c.autoNames + " with an automatic name";
    }

    static String patch(List<LintEntry> entries) {
        Map<String, List<LintEntry>> groups = new java.util.TreeMap<String, List<LintEntry>>();
        Set<String> seen = new HashSet<String>();
        for (LintEntry e : entries) {
            if (e.proposedName == null || e.runtimeClass == null) continue;
            if (!seen.add(joinKey(e))) continue;   // one line per field, one comment per text entry
            List<LintEntry> g = groups.get(e.runtimeClass);
            if (g == null) groups.put(e.runtimeClass, g = new ArrayList<LintEntry>());
            g.add(e);
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<LintEntry>> g : groups.entrySet()) {
            List<LintEntry> list = g.getValue();
            Collections.sort(list, new Comparator<LintEntry>() {
                public int compare(LintEntry a, LintEntry b) {
                    int c = nullsLast(a.field, b.field);
                    if (c == 0) c = nullsLast(a.text, b.text);
                    return c != 0 ? c : nullsLast(a.proposedName, b.proposedName);
                }
            });
            if (sb.length() > 0) sb.append('\n');
            sb.append("// ").append(g.getKey()).append('\n');
            for (LintEntry e : list) {
                if (e.field != null) {
                    if (e.declaringClass == null || e.declaringClass.equals(e.runtimeClass)) {
                        sb.append(e.field).append(".setName(\"").append(lit(e.proposedName)).append("\");\n");
                    } else {
                        sb.append("// ").append(e.field).append(" is declared in ").append(simple(e.declaringClass))
                                .append(": set \"").append(lit(e.proposedName)).append("\" in ")
                                .append(simple(e.runtimeClass)).append('\n');
                    }
                } else if ("text".equals(e.source)) {
                    sb.append("// ").append(e.type).append(" \"").append(lit(e.text))
                            .append("\" has no field: setName(\"").append(lit(e.proposedName))
                            .append("\") where it is created\n");
                } else if ("label".equals(e.source)) {
                    sb.append("// ").append(e.type).append(" with the label \"").append(lit(e.label))
                            .append("\" has no field: setName(\"").append(lit(e.proposedName))
                            .append("\") where it is created\n");
                }
            }
        }
        return sb.toString();
    }

    /**
     * Escapes a value for a Java string literal. Every backslash is doubled, so no unicode escape can form.
     * Null gives "".
     */
    static String lit(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"': sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String simple(String cls) {
        return cls == null ? null : cls.substring(cls.lastIndexOf('.') + 1);
    }

    private static String cell(String s) {
        return s == null ? "-" : s.replaceAll("\\r\\n|[\\r\\n]", " ");
    }

    private static int nullsLast(String a, String b) {
        if (a == null) return b == null ? 0 : 1;
        if (b == null) return -1;
        return a.compareTo(b);
    }
}
