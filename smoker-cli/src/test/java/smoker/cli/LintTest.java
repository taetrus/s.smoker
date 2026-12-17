package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;
import smoker.core.model.LintEntry;
import smoker.core.model.LintFile;
import smoker.core.model.RunResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The lint command: read, table, summary and patch (WP-09). */
public class LintTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static LintEntry entry(String window, String runtime, String declaring, String field, String type,
                                   String text, String auto, String proposed, String source) {
        LintEntry e = new LintEntry();
        e.window = window;
        e.runtimeClass = runtime;
        e.declaringClass = declaring;
        e.field = field;
        e.type = type;
        e.text = text;
        e.autoName = auto;
        e.proposedName = proposed;
        e.source = source;
        return e;
    }

    private static LintEntry fieldEntry(String field, String proposed) {
        return entry("orders", "nametest.OrdersPanel", "nametest.OrdersPanel", field, "JButton", "Save", null, proposed, "field");
    }

    private static LintEntry textEntry(String window, String proposed) {
        return entry(window, "nametest.SettingsDialogPanel", null, null, "JButton", "OK", null, proposed, "text");
    }

    private void result(String dir, LintEntry... entries) throws Exception {
        Path d = tmp.getRoot().toPath().resolve(dir);
        Files.createDirectories(d);
        RunResult r = new RunResult();
        r.lint.addAll(Arrays.asList(entries));
        Json.write(d.resolve("run-result.json"), r);
    }

    @Test
    public void readJoinsEntriesOfAllRuns() throws Exception {
        LintEntry shared = fieldEntry("saveButton", "orders.btn.save");
        result("a", shared, fieldEntry("a1", "orders.btn.a1"));
        result("b", fieldEntry("saveButton", "orders.btn.save"), fieldEntry("b1", "orders.btn.b1"));
        List<LintEntry> all = Lint.read(tmp.getRoot().toPath());
        assertEquals(3, all.size());
    }

    /** WP-09: a record session writes {@code <scenario>.lint.json}; lint reads it beside the run results. */
    @Test
    public void readJoinsLintFilesOfRecordSessions() throws Exception {
        result("out/a", fieldEntry("saveButton", "orders.btn.save"));
        Path scenarios = tmp.getRoot().toPath().resolve("scenarios");
        Files.createDirectories(scenarios);
        LintFile f = new LintFile();
        f.scenarioName = "walk";
        f.lint.add(fieldEntry("saveButton", "orders.btn.save"));
        f.lint.add(fieldEntry("deleteButton", "orders.btn.delete"));
        Json.write(scenarios.resolve("walk.lint.json"), f);
        Json.write(scenarios.resolve("walk.json"), new RunResult());   // a scenario file is not read
        Lint.Loaded loaded = Lint.load(tmp.getRoot().toPath());
        assertEquals(2, loaded.files);
        assertEquals(2, loaded.entries.size());
    }

    @Test
    public void lintOfARecordSessionOnlyExitsZero() throws Exception {
        LintFile f = new LintFile();
        f.lint.add(fieldEntry("saveButton", "orders.btn.save"));
        Json.write(tmp.getRoot().toPath().resolve("walk.lint.json"), f);
        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("run", tmp.getRoot().toPath().toString());
        assertEquals(0, LintCommand.run(o));
    }

    @Test
    public void summaryCountsFieldAndTextProposals() {
        List<LintEntry> l = new ArrayList<LintEntry>();
        l.add(entry("w", "p.A", "p.A", "a", "JButton", "A", "x", "w.btn.a", "field"));
        l.add(entry("w", "p.A", "p.A", "b", "JButton", "B", null, "w.btn.b", "field"));
        l.add(entry("w", "p.A", null, null, "JButton", "C", "y", "w.btn.c", "text"));
        l.add(entry("w", "p.A", null, null, "JButton", "D", null, null, null));
        l.add(entry("w", "p.A", null, null, "JTextField", null, null, "w.txt.e", "label"));
        assertEquals("5 unnamed interactive component(s), 4 with a proposed name (80 %: 2 from fields, 1 from text,"
                + " 1 from labels), 2 with an automatic name", Lint.summary(l));
    }

    @Test
    public void patchWritesSetNameLinesPerClass() {
        String p = Lint.patch(Arrays.asList(fieldEntry("saveButton", "orders.btn.save")));
        assertTrue(p, p.contains("// nametest.OrdersPanel\n"));
        assertTrue(p, p.contains("saveButton.setName(\"orders.btn.save\");\n"));
    }

    @Test
    public void superclassFieldGivesAComment() {
        String p = Lint.patch(Arrays.asList(entry("orders2", "nametest.OrdersPanel2", "nametest.BasePanel", "okButton",
                "JButton", "OK", null, "orders2.btn.ok", "field")));
        assertTrue(p, p.contains("// okButton is declared in BasePanel: set \"orders2.btn.ok\" in OrdersPanel2\n"));
    }

    @Test
    public void textProposalGivesAComment() {
        String p = Lint.patch(Arrays.asList(entry("settings", "nametest.SettingsPanel", null, null, "JButton", "Cancel",
                null, "settings.btn.cancel", "text")));
        assertTrue(p, p.contains("// JButton \"Cancel\" has no field: setName(\"settings.btn.cancel\") where it is created\n"));
    }

    /** One field is one line of code: the same field in two windows is one row; the first one wins. */
    @Test
    public void readJoinsAFieldOfTwoWindowsToOneRow() throws Exception {
        result("a", entry("[Main]", "p.BarPanel", "p.BarPanel", "okButton", "JButton", "OK", null, "bar.btn.ok", "field"),
                entry("[Bar]", "p.BarPanel", "p.BarPanel", "okButton", "JButton", "OK", null, "bar.btn.ok2", "field"));
        List<LintEntry> all = Lint.read(tmp.getRoot().toPath());
        assertEquals(1, all.size());
        assertEquals("bar.btn.ok", all.get(0).proposedName);
    }

    /** Three equal buttons without a field that the agent suffixed stay three rows. */
    @Test
    public void readKeepsTextEntriesWithDistinctProposals() throws Exception {
        result("a", textEntry("[S]", "settingsDialog.btn.ok"), textEntry("[S]", "settingsDialog.btn.ok2"),
                textEntry("[S]", "settingsDialog.btn.ok3"));
        result("b", textEntry("[S]", "settingsDialog.btn.ok"));
        List<LintEntry> all = Lint.read(tmp.getRoot().toPath());
        assertEquals(3, all.size());
        assertTrue(Lint.summary(all), Lint.summary(all).startsWith("3 unnamed interactive component(s), 3 with"));
    }

    @Test
    public void patchWritesOneLinePerFieldAndOneCommentPerTextEntry() {
        String p = Lint.patch(Arrays.asList(
                entry("[Main]", "p.BarPanel", "p.BarPanel", "okButton", "JButton", "OK", null, "bar.btn.ok", "field"),
                entry("[Bar]", "p.BarPanel", "p.BarPanel", "okButton", "JButton", "OK", null, "bar.btn.ok2", "field"),
                entry("[Main]", "p.BarPanel", null, null, "JButton", "Go", null, "bar.btn.go", "text"),
                entry("[Bar]", "p.BarPanel", null, null, "JButton", "Go", null, "bar.btn.go", "text"),
                entry("[Bar]", "p.BarPanel", null, null, "JButton", "Go", null, "bar.btn.go2", "text")));
        assertEquals("// p.BarPanel\n"
                + "okButton.setName(\"bar.btn.ok\");\n"
                + "// JButton \"Go\" has no field: setName(\"bar.btn.go\") where it is created\n"
                + "// JButton \"Go\" has no field: setName(\"bar.btn.go2\") where it is created\n", p);
    }

    /** WP-09 follow-up: a label proposal without a field gives a comment with the label. */
    @Test
    public void labelProposalGivesAComment() {
        LintEntry e = entry("settings", "nametest.SettingsPanel", null, null, "JTextField", null, null,
                "settings.txt.baseUrl", "label");
        e.label = "Base URL:";
        String p = Lint.patch(Arrays.asList(e));
        assertTrue(p, p.contains("// JTextField with the label \"Base URL:\" has no field: setName(\"settings.txt.baseUrl\")"
                + " where it is created\n"));
        assertTrue(Lint.table(Arrays.asList(e)).contains("Base URL:"));
    }

    /** WP-09 follow-up: a generated field with a text proposal still gives a setName line on the field. */
    @Test
    public void generatedFieldWithATextProposalGivesASetNameLine() {
        String p = Lint.patch(Arrays.asList(entry("orders", "nametest.OrdersPanel", "nametest.OrdersPanel", "jButton1",
                "JButton", "Save", "@OrdersPanel.jButton1", "orders.btn.save", "text")));
        assertTrue(p, p.contains("jButton1.setName(\"orders.btn.save\");\n"));
    }

    @Test
    public void litOfNullIsEmpty() {
        assertEquals("", Lint.lit(null));
    }

    @Test
    public void lintWithoutRunResultsExitsTwo() throws Exception {
        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("run", tmp.getRoot().toPath().toString());
        assertEquals(2, LintCommand.run(o));
    }

    @Test
    public void lintWritesPatchFile() throws Exception {
        result("a", fieldEntry("saveButton", "orders.btn.save"));
        Path patch = tmp.getRoot().toPath().resolve("sub/p.txt");
        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("run", tmp.getRoot().toPath().toString());
        o.put("emit-patch", patch.toString());
        assertEquals(0, LintCommand.run(o));
        assertTrue(new String(Files.readAllBytes(patch), StandardCharsets.UTF_8).contains("saveButton.setName"));
    }

    @Test
    public void patchEscapesTextAndStaysOnOneLine() {
        String p = Lint.patch(Arrays.asList(entry("settings", "nametest.SettingsPanel", null, null, "JButton",
                "say \"hi\" \\u00zz\nline2\r", null, "a\"b\\c", "text")));
        assertEquals("// nametest.SettingsPanel\n"
                + "// JButton \"say \\\"hi\\\" \\\\u00zz\\nline2\\r\" has no field: setName(\"a\\\"b\\\\c\") where it is created\n", p);
        assertEquals("a\\\"b\\\\c", Lint.lit("a\"b\\c"));
    }

    @Test
    public void tableFlattensLineBreaks() {
        String t = Lint.table(Arrays.asList(entry("w", "p.A", null, null, "JButton", "a\nb", null, null, null)));
        assertEquals(2, t.split("\n").length);
    }

    @Test
    public void unwritablePatchTargetExitsTwo() throws Exception {
        result("a", fieldEntry("saveButton", "orders.btn.save"));
        Path blocker = tmp.newFile("blocker").toPath();
        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("run", tmp.getRoot().toPath().resolve("a").toString());
        o.put("emit-patch", blocker.resolve("p.txt").toString());
        assertEquals(2, LintCommand.run(o));
    }

    /** WP-07 (R-41): the three forms of the baseline key ignore the window and the proposal. */
    @Test
    public void baselineKeyForms() {
        LintEntry f = fieldEntry("saveButton", "orders.btn.save");
        assertEquals("field|nametest.OrdersPanel|saveButton", Lint.baselineKey(f));
        f.text = "Other";
        f.window = "other window";
        f.proposedName = "x.y";
        assertEquals("field|nametest.OrdersPanel|saveButton", Lint.baselineKey(f));
        LintEntry t1 = textEntry("w1", "a.ok");
        LintEntry t2 = textEntry("w2", "a.ok2");
        assertEquals("text|nametest.SettingsDialogPanel|JButton|OK", Lint.baselineKey(t1));
        assertEquals(Lint.baselineKey(t1), Lint.baselineKey(t2));
        LintEntry n = entry("w", "p.A", null, null, "JTable", null, null, null, null);
        assertEquals("none|p.A|JTable", Lint.baselineKey(n));
        n.text = "";
        assertEquals("none|p.A|JTable", Lint.baselineKey(n));
    }

    @Test
    public void baselineOfSortsAndJoins() {
        LintEntry b = fieldEntry("b", "x.b");
        LintEntry a = fieldEntry("a", "x.a");
        LintEntry a2 = fieldEntry("a", "x.other");
        LintBaseline base = LintBaseline.of(Arrays.asList(b, a, a2));
        assertEquals(1, base.version);
        assertEquals(2, base.entries.size());
        assertEquals("field|nametest.OrdersPanel|a", base.entries.get(0).key);
        assertEquals("x.a", base.entries.get(0).proposedName);
        assertEquals("nametest.OrdersPanel", base.entries.get(0).runtimeClass);
        assertEquals(2, base.keys().size());
    }

    // ---- WP-10: data methods and the session set (R-51) ----------------------------------------

    @Test
    public void countsBySource() {
        LintEntry label = fieldEntry("x", "a.x");
        label.source = "label";
        LintEntry auto = textEntry("w", "a.ok");
        auto.autoName = "auto.ok";
        Lint.Counts c = Lint.counts(Arrays.asList(fieldEntry("a", "a.a"), auto, label,
                entry("w", "p.A", null, null, "JTable", null, null, null, null)));
        assertEquals(4, c.unnamed);
        assertEquals(3, c.proposed);
        assertEquals(1, c.fromFields);
        assertEquals(1, c.fromText);
        assertEquals(1, c.fromLabels);
        assertEquals(1, c.autoNames);
    }

    @Test
    public void summaryTextIsUnchanged() {
        LintEntry label = fieldEntry("x", "a.x");
        label.source = "label";
        LintEntry auto = textEntry("w", "a.ok");
        auto.autoName = "auto.ok";
        String s = Lint.summary(Arrays.asList(fieldEntry("a", "a.a"), auto, label,
                entry("w", "p.A", null, null, "JTable", null, null, null, null)));
        assertEquals("4 unnamed interactive component(s), 3 with a proposed name (75 %: 1 from fields, 1 from text, "
                + "1 from labels), 1 with an automatic name", s);
        assertEquals("0 unnamed interactive component(s), 0 with a proposed name (0 %: 0 from fields, 0 from text, "
                + "0 from labels), 0 with an automatic name", Lint.summary(new ArrayList<LintEntry>()));
    }

    @Test
    public void compareCountsNewAndNotFound() {
        LintEntry a = fieldEntry("a", "x.a");
        LintEntry b = fieldEntry("b", "x.b");
        LintEntry b2 = fieldEntry("b", "x.b2");
        java.util.Set<String> keys = new java.util.HashSet<String>(Arrays.asList(
                Lint.baselineKey(a), "field|gone|gone"));
        LintBaseline.Comparison c = LintBaseline.compare(Arrays.asList(a, b, b2), keys);
        assertEquals(2, c.results);
        assertEquals(1, c.inBaseline);
        assertEquals(1, c.newCount);
        assertEquals(1, c.notFound);
        assertEquals(2, c.newEntries.size());
    }

    @Test
    public void sessionSetIsLintFilesAndTheNewestRun() throws Exception {
        Path s = tmp.getRoot().toPath().resolve("session");
        Files.createDirectories(s.resolve("scenarios"));
        SessionFile.write(s, "app", null, 20, null);
        Files.write(s.resolve("suite.json"), "{\"scenarios\": [\"scenarios/walk.json\"]}".getBytes(StandardCharsets.UTF_8));
        Json.write(s.resolve("scenarios/walk.json"), new RunResult());
        LintFile f = new LintFile();
        f.lint.add(fieldEntry("saveButton", "orders.btn.save"));
        Json.write(s.resolve("scenarios/walk.lint.json"), f);
        for (String[] run : new String[][] {{"20250101-000000", "oldButton"}, {"20250102-000000", "newButton"}}) {
            Path d = s.resolve("runs").resolve(run[0]);
            Files.createDirectories(d);
            RunResult r = new RunResult();
            r.lint.add(fieldEntry(run[1], "orders.btn." + run[1]));
            r.lint.add(fieldEntry("saveButton", "orders.btn.other"));
            Json.write(d.resolve("run-result.json"), r);
            Files.write(d.resolve("job-result.json"), "{}".getBytes(StandardCharsets.UTF_8));
        }
        Lint.Loaded loaded = Lint.loadSession(SessionFile.read(s));
        List<String> fields = new ArrayList<String>();
        for (LintEntry e : loaded.entries) fields.add(e.field);
        assertEquals(Arrays.asList("saveButton", "newButton"), fields);
        assertEquals("the lint file wins", "orders.btn.save", loaded.entries.get(0).proposedName);
        assertEquals(2, loaded.files);
    }

    @Test
    public void theNamesComeFromTheNewestRunThatHasAResult() throws Exception {
        Path s = tmp.getRoot().toPath().resolve("session-r");
        Files.createDirectories(s.resolve("scenarios"));
        SessionFile.write(s, "app", null, 20, null);
        Files.write(s.resolve("suite.json"), "{\"scenarios\": [\"scenarios/walk.json\"]}".getBytes(StandardCharsets.UTF_8));
        Path old = s.resolve("runs").resolve("20250101-000000");
        Files.createDirectories(old);
        RunResult r = new RunResult();
        r.lint.add(fieldEntry("oldButton", "orders.btn.old"));
        Json.write(old.resolve("run-result.json"), r);
        Files.write(old.resolve("job-result.json"), "{}".getBytes(StandardCharsets.UTF_8));
        Path fresh = s.resolve("runs").resolve("20250102-000000");
        Files.createDirectories(fresh);
        Files.write(fresh.resolve(SessionRuns.LOCK), new byte[0]);
        List<String> fields = new ArrayList<String>();
        for (LintEntry e : Lint.loadSession(SessionFile.read(s)).entries) fields.add(e.field);
        assertEquals(Arrays.asList("oldButton"), fields);
    }

    @Test
    public void afterARunOfOneScenarioTheOtherScenarioKeepsItsNamesOfAnEarlierRun() throws Exception {
        Path s = tmp.getRoot().toPath().resolve("session-only");
        Files.createDirectories(s.resolve("scenarios"));
        SessionFile.write(s, "app", null, 20, null);
        Files.write(s.resolve("suite.json"), "{\"scenarios\": [\"scenarios\"]}".getBytes(StandardCharsets.UTF_8));
        Json.write(s.resolve("scenarios/a.json"), new RunResult());
        Json.write(s.resolve("scenarios/b.json"), new RunResult());
        onlyRunFolder(s, "20250101-000000", null, "a", "aOld", "b", "bOld");
        onlyRunFolder(s, "20250102-000000", "a", "a", "aNew");
        for (boolean strict : new boolean[] {false, true}) {
            SessionFile session = SessionFile.read(s);
            Lint.Loaded loaded = strict ? Lint.loadSessionStrict(session) : Lint.loadSession(session);
            List<String> fields = new ArrayList<String>();
            for (LintEntry e : loaded.entries) fields.add(e.field);
            assertEquals("strict " + strict, Arrays.asList("aNew", "bOld"), fields);
        }
    }

    /** A run folder with a job result: pairs of a key and the field of its one lint entry. */
    private static void onlyRunFolder(Path s, String id, String only, String... keyAndField) throws Exception {
        Path d = s.resolve("runs").resolve(id);
        smoker.core.model.JobResult job = new smoker.core.model.JobResult();
        if (only != null) job.only = Arrays.asList(only);
        for (int i = 0; i < keyAndField.length; i += 2) {
            RunResult r = new RunResult();
            r.lint.add(fieldEntry(keyAndField[i + 1], "x." + keyAndField[i + 1]));
            Json.write(d.resolve(keyAndField[i]).resolve("run-result.json"), r);
            smoker.core.model.JobResult.Scenario js = new smoker.core.model.JobResult.Scenario();
            js.key = keyAndField[i];
            js.dir = keyAndField[i];
            js.status = RunResult.Status.PASS;
            job.scenarios.add(js);
        }
        Json.write(d.resolve("job-result.json"), job);
    }
}
