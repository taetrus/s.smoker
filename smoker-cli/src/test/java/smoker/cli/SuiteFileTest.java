package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The suite file of {@code run --suite} (WP-05, F-03, F-04). */
public class SuiteFileTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path file(String rel, String json) throws Exception {
        Path f = tmp.getRoot().toPath().resolve(rel);
        Files.createDirectories(f.getParent());
        Files.write(f, json.replace('\'', '"').getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private Path scenario(String rel) throws Exception {
        String stem = rel.substring(rel.lastIndexOf('/') + 1).replace(".json", "");
        return file(rel, "{'schemaVersion': 2, 'name': '" + stem + "', 'steps': []}");
    }

    private Path suite(String json) throws Exception {
        return file("suite.json", json);
    }

    private void refused(Path suite, String message) throws Exception {
        try {
            SuiteFile.read(suite);
            fail("accepted, expected: " + message);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("suite: "));
            assertTrue(e.getMessage(), e.getMessage().contains(message));
        }
    }

    @Test
    public void aSkippedResetScenarioIsRefused() throws Exception {
        scenario("a.json");
        file("reset.json", "{'schemaVersion': 2, 'name': 'reset', 'skip': true, 'steps': []}");
        refused(suite("{'app': 'x', 'resetScenario': 'reset.json', 'scenarios': ['a.json']}"),
                "the reset scenario reset is skipped");
    }

    @Test
    public void readsTheExampleOfTheDesign() throws Exception {
        Path login = scenario("scenarios/login.json");
        scenario("scenarios/orders/b.json");
        Path a = scenario("scenarios/orders/a.json");
        smoker.core.io.ScenarioFiles.writeGolden(a, "a", new java.util.LinkedHashMap<String, smoker.core.model.Snapshot>());
        Path reset = scenario("scenarios/reset.json");
        Path s = suite("{'app': 'java {agent} -jar x.jar', 'workDir': 'work',"
                + " 'agentConfig': {'log': 'logs/app.log', 'failLevel': 'ERROR', 'edtHangMs': 5000},"
                + " 'before': [{'command': 'sim.bat', 'background': true, 'readyPort': 5020, 'readyTimeoutS': 30}],"
                + " 'reset': [{'command': 'load.bat', 'timeoutS': 10}],"
                + " 'resetScenario': 'scenarios/reset.json',"
                + " 'after': [{'command': 'stop.bat'}],"
                + " 'scenarios': ['scenarios/login.json', 'scenarios/orders']}");
        SuiteFile f = SuiteFile.read(s);
        assertEquals("java {agent} -jar x.jar", f.app);
        assertEquals(tmp.getRoot().toPath().resolve("work").toAbsolutePath().normalize(), f.workDir);
        assertEquals(2, f.agentConfig.size());
        assertEquals("ERROR", f.agentConfig.get("failLevel"));
        assertEquals("5000", f.agentConfig.get("edtHangMs"));
        assertEquals(1, f.logFiles.size());
        assertEquals("logs/app.log", f.logFiles.get(0));
        assertEquals(1, f.before.size());
        assertEquals("sim.bat", f.before.get(0).command);
        assertTrue(f.before.get(0).background);
        assertEquals(Integer.valueOf(5020), f.before.get(0).readyPort);
        assertEquals(30, f.before.get(0).readyTimeoutS);
        assertEquals(60, f.before.get(0).timeoutS);
        assertEquals(10, f.reset.get(0).timeoutS);
        assertFalse(f.reset.get(0).background);
        assertNull(f.reset.get(0).readyPort);
        assertEquals("stop.bat", f.after.get(0).command);
        assertEquals(reset.toAbsolutePath().normalize(), f.resetScenario);
        assertEquals("reset", f.parsedReset.name);
        assertEquals(3, f.scenarios.size());
        assertEquals(login.toAbsolutePath().normalize(), f.scenarios.get(0));
        assertEquals("a.json", f.scenarios.get(1).getFileName().toString());
        assertEquals("b.json", f.scenarios.get(2).getFileName().toString());
        assertEquals(3, f.parsed.size());
        assertEquals("login", f.parsed.get(f.scenarios.get(0)).name);
    }

    @Test
    public void defaultsWithoutOptionalFields() throws Exception {
        scenario("a.json");
        SuiteFile f = SuiteFile.read(suite("{'app': 'x', 'scenarios': ['a.json']}"));
        assertEquals(java.nio.file.Paths.get("").toAbsolutePath().normalize(), f.workDir);
        assertTrue(f.agentConfig.isEmpty());
        assertTrue(f.logFiles.isEmpty());
        assertTrue(f.before.isEmpty() && f.reset.isEmpty() && f.after.isEmpty());
        assertNull(f.resetScenario);
        assertNull(f.parsedReset);
    }

    @Test
    public void unknownFieldIsRefused() throws Exception {
        scenario("a.json");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'aftr': []}"), "suite: unknown field 'aftr'");
    }

    @Test
    public void unknownAgentKeyIsRefused() throws Exception {
        scenario("a.json");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'agentConfig': {'failLevl': 'ERROR'}}"),
                "unknown agentConfig key 'failLevl'");
    }

    @Test
    public void conditionKeysInAgentConfig() throws Exception {
        scenario("a.json");
        SuiteFile f = SuiteFile.read(suite("{'app': 'x', 'scenarios': ['a.json'], 'agentConfig': {'locale': 'en_US',"
                + " 'timeZone': 'UTC', 'lookAndFeel': 'crossplatform', 'windowSize': '1280x800'}}"));
        assertEquals("en_US", f.agentConfig.get("locale"));
        assertEquals("UTC", f.agentConfig.get("timeZone"));
        assertEquals("crossplatform", f.agentConfig.get("lookAndFeel"));
        assertEquals("1280x800", f.agentConfig.get("windowSize"));
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'agentConfig': {'locale': ''}}"),
                "suite: locale: '' is not a language tag (example: en-US)");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'agentConfig': {'windowSize': 'big'}}"),
                "suite: windowSize: 'big' is not <width>x<height> (example: 1280x800)");
    }

    @Test
    public void unknownCommandFieldIsRefused() throws Exception {
        scenario("a.json");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'after': [{'command': 'c', 'timeout': 5}]}"),
                "unknown field 'timeout' in after[0]");
    }

    @Test
    public void logAsStringOrArray() throws Exception {
        scenario("a.json");
        SuiteFile one = SuiteFile.read(suite("{'app': 'x', 'scenarios': ['a.json'], 'agentConfig': {'log': 'a,b.log'}}"));
        assertEquals(1, one.logFiles.size());
        assertEquals("a,b.log", one.logFiles.get(0));
        assertFalse(one.agentConfig.containsKey("log"));
        SuiteFile two = SuiteFile.read(suite("{'app': 'x', 'scenarios': ['a.json'], 'agentConfig': {'log': ['l1', 'l2']}}"));
        assertEquals(2, two.logFiles.size());
        assertEquals("l2", two.logFiles.get(1));
    }

    @Test
    public void backgroundOnlyInBefore() throws Exception {
        scenario("a.json");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'after': [{'command': 'c', 'background': true}]}"),
                "background is permitted only in before");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'reset': [{'command': 'c', 'background': true}]}"),
                "background is permitted only in before");
    }

    @Test
    public void readyPortOnlyWithBackground() throws Exception {
        scenario("a.json");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'before': [{'command': 'c', 'readyPort': 80}]}"),
                "readyPort needs background");
    }

    @Test
    public void appAndScenariosAreRequired() throws Exception {
        scenario("a.json");
        refused(suite("{'scenarios': ['a.json']}"), "missing field 'app'");
        refused(suite("{'app': 'x'}"), "missing field 'scenarios'");
        refused(suite("{'app': 'x', 'scenarios': []}"), "'scenarios' has no scenario");
    }

    @Test
    public void sameScenarioNameInTwoFoldersIsRefused() throws Exception {
        scenario("a/x.json");
        scenario("b/x.json");
        refused(suite("{'app': 'x', 'scenarios': ['a', 'b']}"), "suite: two scenarios have the name 'x'");
    }

    @Test
    public void scenarioNamesDifferingInCaseAreRefused() throws Exception {
        scenario("a/Login.json");
        scenario("b/login.json");
        refused(suite("{'app': 'x', 'scenarios': ['a', 'b']}"), "suite: two scenarios have the name");
    }

    @Test
    public void folderWithASemicolonInItsNameIsListed() throws Exception {
        scenario("a;b/one.json");
        scenario("a;b/two.json");
        SuiteFile f = SuiteFile.read(suite("{'app': 'x', 'scenarios': ['a;b']}"));
        assertEquals(2, f.scenarios.size());
        assertEquals("one.json", f.scenarios.get(0).getFileName().toString());
    }

    @Test
    public void wrongNumbersAndChoicesInAgentConfigAreRefused() throws Exception {
        scenario("a.json");
        String head = "{'app': 'x', 'scenarios': ['a.json'], 'agentConfig': ";
        refused(suite(head + "{'stopTimeoutMs': 'abc'}}"), "agentConfig.stopTimeoutMs");
        refused(suite(head + "{'stopTimeoutMs': -5}}"), "agentConfig.stopTimeoutMs");
        refused(suite(head + "{'edtHangMs': '1.5'}}"), "agentConfig.edtHangMs");
        refused(suite(head + "{'screenshots': false}}"), "agentConfig.screenshots");
        refused(suite(head + "{'screenshots': 'maybe'}}"), "agentConfig.screenshots");
        refused(suite(head + "{'stopOnFail': 'true'}}"), "suite: 'agentConfig.stopOnFail' must be true or false");
        refused(suite(head + "{'stopOnFail': 1}}"), "suite: 'agentConfig.stopOnFail' must be true or false");
        assertEquals("true", SuiteFile.read(suite(head + "{'stopOnFail': true}}")).agentConfig.get("stopOnFail"));
        assertEquals("false", SuiteFile.read(suite(head + "{'stopOnFail': false}}")).agentConfig.get("stopOnFail"));
        assertEquals("off", SuiteFile.read(suite(head + "{'screenshots': 'off', 'stopTimeoutMs': 0}}"))
                .agentConfig.get("screenshots"));
    }

    @Test
    public void emptyCommandsAndLineBreaksAreRefused() throws Exception {
        scenario("a.json");
        refused(suite("{'app': '  ', 'scenarios': ['a.json']}"), "'app' must not be empty");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'reset': [{'command': ''}]}"), "reset[0].command");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'reset': [{'command': '\\\"\\\"'}]}"), "reset[0].command");
        refused(suite("{'app': '\\\"\\\"', 'scenarios': ['a.json']}"), "'app' must not be empty");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'before': [{'command': ' '}]}"), "before[0].command");
        refused(suite("{'app': 'x\\ny', 'scenarios': ['a.json']}"), "'app' must not contain a line break");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'after': [{'command': 'a\\r\\nb'}]}"), "line break");
        refused(suite("{'app': 'x', 'scenarios': ['a.json'], 'agentConfig': {'failRegex': 'a\\nb'}}"), "line break");
    }

    @Test
    public void missingScenarioFileIsRefused() throws Exception {
        refused(suite("{'app': 'x', 'scenarios': ['nope.json']}"), "nope.json");
    }

    @Test
    public void wrongScenarioFileIsRefused() throws Exception {
        file("old.json", "{'name': 'old', 'steps': []}");
        refused(suite("{'app': 'x', 'scenarios': ['old.json']}"), "old scenario format");
    }

    @Test
    public void malformedSuiteFileIsRefused() throws Exception {
        refused(suite("{'app': "), "suite:");
        refused(tmp.getRoot().toPath().resolve("absent.json"), "suite:");
    }

    @Test
    public void malformedScenarioAndGoldenFilesAreRefusedWithThePrefix() throws Exception {
        Path bad = file("bad.json", "{'schemaVersion': 2, 'name': ");
        refused(suite("{'app': 'x', 'scenarios': ['bad.json']}"), bad.getFileName().toString());
        Path ok = scenario("ok.json");
        file("ok.golden.json", "{'schemaVersion': 2, ");
        refused(suite("{'app': 'x', 'scenarios': ['ok.json']}"), "ok");
    }

    @Test
    public void readyPortIsRangeChecked() throws Exception {
        scenario("a.json");
        for (String port : new String[] {"0", "65536", "4294967297"}) {
            refused(suite("{'app': 'x', 'scenarios': ['a.json'],"
                    + " 'before': [{'command': 'c', 'background': true, 'readyPort': " + port + "}]}"),
                    "before[0]: readyPort must be 1..65535");
        }
        assertEquals(Integer.valueOf(65535), SuiteFile.read(suite("{'app': 'x', 'scenarios': ['a.json'],"
                + " 'before': [{'command': 'c', 'background': true, 'readyPort': 65535}]}")).before.get(0).readyPort);
    }

    private Path oneScenario() throws Exception {
        scenario("a.json");
        return null;
    }

    @Test
    public void theTokenInEachPermittedField() throws Exception {
        oneScenario();
        SuiteFile s = SuiteFile.read(suite("{'app': '{build}/x.exe {agent}', 'workDir': '{build}',"
                + " 'before': [{'command': 'b {build}'}], 'reset': [{'command': 'r {build}'}], 'after': [{'command': 'a {build}'}],"
                + " 'agentConfig': {'log': ['{build}/1.log', '{build}/2.log']}, 'scenarios': ['a.json']}"));
        assertTrue(s.buildToken);
        // An absolute path of the platform: "/b/x" has no drive on Windows (Windows CI run 47687607486).
        Path build = tmp.getRoot().toPath().resolve("b").resolve("x");
        s.applyBuild(build);
        String b = build.toString();
        assertEquals(b + "/x.exe {agent}", s.app);
        assertEquals("b " + b, s.before.get(0).command);
        assertEquals("r " + b, s.reset.get(0).command);
        assertEquals("a " + b, s.after.get(0).command);
        assertEquals(b + "/1.log", s.logFiles.get(0));
        assertEquals(b + "/2.log", s.logFiles.get(1));
        assertEquals(java.nio.file.Paths.get(b).toAbsolutePath().normalize(), s.workDir);
        SuiteFile one = SuiteFile.read(suite("{'app': 'x', 'agentConfig': {'log': '{build}/l.log'}, 'scenarios': ['a.json']}"));
        assertTrue(one.buildToken);
        one.applyBuild(build);
        assertEquals(b + "/l.log", one.logFiles.get(0));
    }

    @Test
    public void theTokenInTheWorkDirKeepsARelativePartAgainstTheSuiteFolder() throws Exception {
        oneScenario();
        SuiteFile s = SuiteFile.read(suite("{'app': 'x', 'workDir': '{build}/sub', 'scenarios': ['a.json']}"));
        assertTrue(s.buildToken);
        Path build = tmp.getRoot().toPath().resolve("b").resolve("x");
        s.applyBuild(build);
        assertEquals(build.resolve("sub").toAbsolutePath().normalize(), s.workDir);
    }

    @Test
    public void noTokenGivesFalseAndApplyChangesNothing() throws Exception {
        oneScenario();
        SuiteFile s = SuiteFile.read(suite("{'app': 'x {agent}', 'workDir': 'w', 'scenarios': ['a.json']}"));
        assertFalse(s.buildToken);
        Path wd = s.workDir;
        s.applyBuild(java.nio.file.Paths.get("/b/x"));
        assertEquals("x {agent}", s.app);
        assertEquals(wd, s.workDir);
    }

    @Test
    public void theTokenInScenariosOrResetScenarioIsAnError() throws Exception {
        oneScenario();
        try {
            SuiteFile.read(suite("{'app': 'x', 'scenarios': ['{build}/a.json']}"));
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("suite: {build} is not permitted in 'scenarios'", e.getMessage());
        }
        try {
            SuiteFile.read(suite("{'app': 'x', 'resetScenario': '{build}/r.json', 'scenarios': ['a.json']}"));
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("suite: {build} is not permitted in 'resetScenario'", e.getMessage());
        }
    }

    @Test
    public void aBuildPathWithABackslashADollarAndABlankIsPlainText() throws Exception {
        oneScenario();
        SuiteFile s = SuiteFile.read(suite("{'app': '\\\"{build}\\\\p2.exe\\\" -vmargs {agent}', 'scenarios': ['a.json']}"));
        String text = "D:\\builds\\p2 (x64)\\$new";
        Path p = java.nio.file.Paths.get(text);
        s.applyBuild(p);
        assertEquals("\"" + p.toString() + "\\p2.exe\" -vmargs {agent}", s.app);
    }

    @Test
    public void aReaderWithoutABuildKeepsTheToken() throws Exception {
        oneScenario();
        SuiteFile s = SuiteFile.read(suite("{'app': '{build}/x', 'workDir': '{build}', 'scenarios': ['a.json']}"));
        assertEquals("{build}/x", s.app);
        assertTrue(s.buildToken);
    }
}
