package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** Which build folder a run uses (WP-14, R-75, spec 7.3). */
public class SessionBuildTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path scenarioFile() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("a.json");
        Files.write(f, "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}".getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private SuiteFile suite(boolean token) throws Exception {
        scenarioFile();
        Path f = tmp.getRoot().toPath().resolve("suite" + token + ".json");
        Files.write(f, ("{\"app\": \"" + (token ? "{build}/x" : "x") + "\", \"scenarios\": [\"a.json\"]}").getBytes(StandardCharsets.UTF_8));
        return SuiteFile.read(f);
    }

    private SessionFile session(Path def) throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("sess");
        Files.createDirectories(dir);
        String build = def == null ? "" : ", \"build\": {\"default\": \"" + def.toString().replace("\\", "\\\\") + "\"}";
        Files.write(dir.resolve("session.json"), ("{\"schemaVersion\": 1, \"name\": \"p\"" + build + "}").getBytes(StandardCharsets.UTF_8));
        return SessionFile.read(dir);
    }

    private Path folder(String name) throws Exception {
        return Files.createDirectories(tmp.getRoot().toPath().resolve(name)).toAbsolutePath().normalize();
    }

    private void refused(String prefix, SuiteFile suite, SessionFile session, String option, String text) {
        try {
            SessionBuild.resolve(prefix, suite, session, option);
            fail("accepted, expected: " + text);
        } catch (IllegalArgumentException e) {
            assertEquals(text, e.getMessage());
        }
    }

    @Test
    public void tokenAndOptionGiveTheOption() throws Exception {
        Path opt = folder("opt");
        Path def = folder("def");
        assertEquals(opt, SessionBuild.resolve("run", suite(true), session(def), opt.toString()));
        assertEquals(opt, SessionBuild.resolve("record", suite(true), session(null), opt.toString()));
        assertEquals(opt, SessionBuild.resolve("run", suite(true), null, opt.toString()));
    }

    @Test
    public void tokenNoOptionGivesTheDefault() throws Exception {
        Path def = folder("def");
        assertEquals(def, SessionBuild.resolve("run", suite(true), session(def), null));
        assertEquals(def, SessionBuild.resolve("record", suite(true), session(def), null));
    }

    @Test
    public void tokenNoOptionNoDefaultIsAnError() throws Exception {
        String t = " the suite has {build}: give --build, or set build.default in session.json";
        refused("run", suite(true), session(null), null, "run:" + t);
        refused("record", suite(true), session(null), null, "record:" + t);
        refused("run", suite(true), null, null, "run:" + t);
    }

    @Test
    public void noTokenWithOptionIsAnError() throws Exception {
        Path opt = folder("opt");
        refused("run", suite(false), session(null), opt.toString(), "run: --build needs the token {build} in the suite file");
        refused("record", suite(false), null, opt.toString(), "record: --build needs the token {build} in the suite file");
        refused("run", suite(false), session(folder("def")), opt.toString(), "run: --build needs the token {build} in the suite file");
    }

    @Test
    public void noTokenNoOptionGivesNull() throws Exception {
        assertNull(SessionBuild.resolve("run", suite(false), session(folder("def")), null));
        assertNull(SessionBuild.resolve("run", suite(false), null, null));
    }

    @Test
    public void aRelativeOptionIsResolvedAgainstTheCurrentDirectory() throws Exception {
        Path rel = Paths.get("target");
        Path got = SessionBuild.resolve("run", suite(true), null, "target/../target");
        assertEquals(rel.toAbsolutePath().normalize(), got);
    }

    @Test
    public void aBuildThatIsAFileGivesNotAFolder() throws Exception {
        Path file = scenarioFile();
        refused("run", suite(true), null, file.toString(), "run: the build is not a folder: " + file.toAbsolutePath().normalize());
        Path missing = tmp.getRoot().toPath().resolve("missing").toAbsolutePath().normalize();
        refused("record", suite(true), session(missing), null, "record: the build is not a folder: " + missing);
    }
}
