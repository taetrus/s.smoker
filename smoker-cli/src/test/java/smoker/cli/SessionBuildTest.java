package smoker.cli;

import org.junit.Assume;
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

    private SessionFile sessionWithDir(Path dir, Path def) throws Exception {
        Path sd = tmp.getRoot().toPath().resolve("sessb");
        Files.createDirectories(sd);
        StringBuilder b = new StringBuilder("{\"schemaVersion\": 1, \"name\": \"p\", \"build\": {");
        boolean first = true;
        if (dir != null) {
            b.append("\"dir\": \"").append(dir.toString().replace("\\", "\\\\")).append("\"");
            first = false;
        }
        if (def != null) b.append(first ? "" : ", ").append("\"default\": \"").append(def.toString().replace("\\", "\\\\")).append("\"");
        b.append("}}");
        if (dir == null && def == null) b.setLength(0);
        if (b.length() == 0) b.append("{\"schemaVersion\": 1, \"name\": \"p\"}");
        Files.write(sd.resolve("session.json"), b.toString().getBytes(StandardCharsets.UTF_8));
        return SessionFile.read(sd);
    }

    private static java.util.List<String> names(com.google.gson.JsonObject o) {
        java.util.List<String> r = new java.util.ArrayList<String>();
        for (com.google.gson.JsonElement e : o.getAsJsonArray("list")) r.add(e.getAsJsonObject().get("name").getAsString());
        return r;
    }

    @Test
    public void listGivesTheDefaultAndTheSubfoldersNewestFirst() throws Exception {
        Path dir = folder("builds");
        Path a = Files.createDirectories(dir.resolve("4710"));
        Path b = Files.createDirectories(dir.resolve("4711"));
        Path c = Files.createDirectories(dir.resolve("4712"));
        Files.setLastModifiedTime(a, java.nio.file.attribute.FileTime.fromMillis(1000000L));
        Files.setLastModifiedTime(b, java.nio.file.attribute.FileTime.fromMillis(3000000L));
        Files.setLastModifiedTime(c, java.nio.file.attribute.FileTime.fromMillis(2000000L));
        Path def = folder("current");
        com.google.gson.JsonObject o = SessionBuild.list(sessionWithDir(dir, def));
        assertEquals(java.util.Arrays.asList("4711", "4712", "4710"), names(o));
        assertEquals(3000000L, o.getAsJsonArray("list").get(0).getAsJsonObject().get("modifiedAt").getAsLong());
        com.google.gson.JsonObject d = o.getAsJsonObject("default");
        assertEquals("current", d.get("name").getAsString());
        assertEquals(def.toString(), d.get("path").getAsString());
        assertEquals(true, d.get("exists").getAsBoolean());
    }

    @Test
    public void listHasAtMost50() throws Exception {
        Path dir = folder("builds");
        for (int i = 0; i < 60; i++) Files.createDirectories(dir.resolve("b" + i));
        assertEquals(50, names(SessionBuild.list(sessionWithDir(dir, null))).size());
    }

    @Test
    public void aNameThatBreaksTheRuleAFileAndALinkAreNotListed() throws Exception {
        Path dir = folder("builds");
        Files.createDirectories(dir.resolve("4711 rc1"));
        Files.createDirectories(dir.resolve("ok"));
        Files.write(dir.resolve("afile"), new byte[0]);
        Path target = folder("elsewhere");
        try {
            Files.createSymbolicLink(dir.resolve("alink"), target);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            // no link on this system: the other cases still hold
        }
        assertEquals(java.util.Arrays.asList("ok"), names(SessionBuild.list(sessionWithDir(dir, null))));
    }

    @Test
    public void noDirOrADirThatCannotBeReadGivesAnEmptyList() throws Exception {
        assertEquals(0, SessionBuild.list(sessionWithDir(null, folder("d"))).getAsJsonArray("list").size());
        Path missing = tmp.getRoot().toPath().resolve("nothere");
        assertEquals(0, SessionBuild.list(sessionWithDir(missing, null)).getAsJsonArray("list").size());
        assertEquals(false, SessionBuild.list(sessionWithDir(null, null)).has("default"));
    }

    @Test
    public void aDefaultThatDoesNotExistHasExistsFalse() throws Exception {
        Path missing = tmp.getRoot().toPath().resolve("gone").toAbsolutePath().normalize();
        com.google.gson.JsonObject d = SessionBuild.list(sessionWithDir(null, missing)).getAsJsonObject("default");
        assertEquals(false, d.get("exists").getAsBoolean());
    }

    @Test
    public void noTokenGivesTokenFalse() throws Exception {
        scenarioFile();
        Path sd = tmp.getRoot().toPath().resolve("sess2");
        Files.createDirectories(sd);
        Files.write(sd.resolve("session.json"), "{\"schemaVersion\": 1, \"name\": \"p\"}".getBytes(StandardCharsets.UTF_8));
        Files.write(sd.resolve("suite.json"), ("{\"app\": \"x\", \"scenarios\": [\"" + tmp.getRoot().toPath().resolve("a.json").toString().replace("\\", "\\\\") + "\"]}").getBytes(StandardCharsets.UTF_8));
        SessionFile s = SessionFile.read(sd);
        assertEquals(false, SessionBuild.hasToken(s));
        assertEquals(false, SessionBuild.list(s).get("token").getAsBoolean());
        Files.write(sd.resolve("suite.json"), "{".getBytes(StandardCharsets.UTF_8));
        assertEquals(false, SessionBuild.hasToken(s));
        Files.write(sd.resolve("suite.json"), ("{\"app\": \"{build}/x\", \"scenarios\": [\"" + tmp.getRoot().toPath().resolve("a.json").toString().replace("\\", "\\\\") + "\"]}").getBytes(StandardCharsets.UTF_8));
        assertEquals(true, SessionBuild.hasToken(s));
    }

    @Test
    public void namedGivesOnlyAListedName() throws Exception {
        Path dir = folder("builds");
        Files.createDirectories(dir.resolve("4711"));
        SessionFile s = sessionWithDir(dir, null);
        assertEquals(dir.resolve("4711"), SessionBuild.named(s, "4711"));
        assertNull(SessionBuild.named(s, ".."));
        assertNull(SessionBuild.named(s, "."));
        assertNull(SessionBuild.named(s, "a/b"));
        assertNull(SessionBuild.named(s, tmp.getRoot().toString()));
        assertNull(SessionBuild.named(s, "nope"));
        assertNull(SessionBuild.named(s, ""));
    }

    @Test
    public void aWindowsJunctionIsNotListedAndNotNamed() throws Exception {
        Assume.assumeTrue(System.getProperty("os.name", "").startsWith("Windows"));
        Path dir = folder("builds");
        Files.createDirectories(dir.resolve("ok"));
        Path target = folder("elsewhere");
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", dir.resolve("junc").toString(), target.toString())
                .redirectErrorStream(true).start();
        p.getInputStream().close();
        assertEquals(0, p.waitFor());
        SessionFile s = sessionWithDir(dir, null);
        assertEquals(java.util.Arrays.asList("ok"), names(SessionBuild.list(s)));
        assertNull(SessionBuild.named(s, "junc"));
    }
}
