package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The session file session.json (WP-10, R-50). */
public class SessionFileTest {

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

    private Path session(String json) throws Exception {
        return file("s/session.json", json).getParent();
    }

    private void refused(Path folder, String message) throws Exception {
        try {
            SessionFile.read(folder);
            fail("accepted, expected: " + message);
        } catch (IllegalArgumentException e) {
            assertEquals(message, e.getMessage());
        }
    }

    @Test
    public void defaults() throws Exception {
        Path folder = session("{'schemaVersion': 1, 'name': 'pilot'}");
        SessionFile s = SessionFile.read(folder);
        Path abs = folder.toAbsolutePath().normalize();
        assertEquals(abs, s.folder);
        assertEquals("pilot", s.name);
        assertEquals(abs.resolve("suite.json"), s.suite);
        assertEquals(20, s.keepRuns);
        assertEquals(abs.resolve("lint-baseline.json"), s.lintBaseline);
        assertEquals(abs.resolve("runs"), s.runs());
    }

    @Test
    public void unknownFieldIsAnError() throws Exception {
        refused(session("{'schemaVersion': 1, 'name': 'p', 'x': 1}"), "session: unknown field 'x'");
    }

    @Test
    public void nameIsRequired() throws Exception {
        refused(session("{'schemaVersion': 1}"), "session: 'name' is required");
    }

    @Test
    public void schemaVersionMustBeOne() throws Exception {
        refused(session("{'schemaVersion': 2, 'name': 'p'}"), "session: schemaVersion must be 1");
        refused(session("{'name': 'p'}"), "session: schemaVersion must be 1");
    }

    @Test
    public void keepRunsMustNotBeNegative() throws Exception {
        refused(session("{'schemaVersion': 1, 'name': 'p', 'keepRuns': -1}"), "session: keepRuns must be 0 or more");
    }

    @Test
    public void missingFile() throws Exception {
        Path folder = tmp.newFolder("empty").toPath();
        refused(folder, "session: no session.json in " + folder);
    }

    @Test
    public void writeThenRead() throws Exception {
        Path folder = tmp.getRoot().toPath().resolve("new");
        Files.createDirectories(folder);
        SessionFile.write(folder, "pilot", "my/suite.json", 5, "base.json");
        SessionFile s = SessionFile.read(folder);
        Path abs = folder.toAbsolutePath().normalize();
        assertEquals("pilot", s.name);
        assertEquals(abs.resolve("my/suite.json"), s.suite);
        assertEquals(5, s.keepRuns);
        assertEquals(abs.resolve("base.json"), s.lintBaseline);
    }

    @Test
    public void scenarioFilesFollowTheSuite() throws Exception {
        Path a = scenario("s/scenarios/a.json");
        Path b = scenario("s/scenarios/b.json");
        file("s/scenarios/a.golden.json", "{}");
        file("s/scenarios/a.lint.json", "{}");
        Path outside = scenario("other/z.json");
        file("s/suite.json", "{'app': 'x', 'scenarios': ['../other/z.json', 'scenarios', 'missing.json']}");
        file("s/session.json", "{'schemaVersion': 1, 'name': 'p'}");
        List<Path> files = SessionFile.read(tmp.getRoot().toPath().resolve("s")).scenarioFiles();
        assertEquals(java.util.Arrays.asList(outside.toAbsolutePath().normalize(), a.toAbsolutePath().normalize(),
                b.toAbsolutePath().normalize()), files);
    }

    @Test
    public void scenarioFilesOfABrokenSuiteAreEmpty() throws Exception {
        file("s/session.json", "{'schemaVersion': 1, 'name': 'p'}");
        Path folder = tmp.getRoot().toPath().resolve("s");
        assertTrue(SessionFile.read(folder).scenarioFiles().isEmpty());
        file("s/suite.json", "not json");
        assertTrue(SessionFile.read(folder).scenarioFiles().isEmpty());
        file("s/suite.json", "{'scenarios': 5}");
        assertTrue(SessionFile.read(folder).scenarioFiles().isEmpty());
    }

    private static String q(Object o) {
        return o.toString().replace("\\", "\\\\");
    }

    @Test
    public void buildWithBothFields() throws Exception {
        Path abs = tmp.getRoot().toPath().resolve("absdir").toAbsolutePath();
        Path folder = session("{'schemaVersion': 1, 'name': 'p', 'build': {'default': 'cur/x', 'dir': '" + q(abs) + "'}}");
        SessionFile s = SessionFile.read(folder);
        assertEquals(folder.toAbsolutePath().normalize().resolve("cur").resolve("x"), s.buildDefault);
        assertEquals(abs.normalize(), s.buildDir);
    }

    @Test
    public void buildWithOneField() throws Exception {
        SessionFile s = SessionFile.read(session("{'schemaVersion': 1, 'name': 'p', 'build': {'dir': 'b'}}"));
        assertEquals(null, s.buildDefault);
        assertEquals(s.folder.resolve("b"), s.buildDir);
        s = SessionFile.read(session("{'schemaVersion': 1, 'name': 'p', 'build': {'default': 'd/../e'}}"));
        assertEquals(s.folder.resolve("e"), s.buildDefault);
        assertEquals(null, s.buildDir);
    }

    @Test
    public void noBuild() throws Exception {
        SessionFile s = SessionFile.read(session("{'schemaVersion': 1, 'name': 'p'}"));
        assertEquals(null, s.buildDefault);
        assertEquals(null, s.buildDir);
    }

    @Test
    public void wrongBuildFields() throws Exception {
        refused(session("{'schemaVersion': 1, 'name': 'p', 'build': 'x'}"), "session: 'build' must be an object");
        refused(session("{'schemaVersion': 1, 'name': 'p', 'build': {}}"), "session: 'build' needs 'default' or 'dir'");
        refused(session("{'schemaVersion': 1, 'name': 'p', 'build': {'x': 'a'}}"), "session: unknown field 'build.x'");
        refused(session("{'schemaVersion': 1, 'name': 'p', 'build': {'default': 5}}"), "session: 'build.default' must be a string");
        refused(session("{'schemaVersion': 1, 'name': 'p', 'build': {'dir': ''}}"), "session: 'build.dir' must not be empty");
    }

    @Test
    public void aBuildFolderThatDoesNotExistIsNoError() throws Exception {
        SessionFile s = SessionFile.read(session("{'schemaVersion': 1, 'name': 'p', 'build': {'default': 'nothing'}}"));
        assertTrue(!Files.exists(s.buildDefault));
    }
}
