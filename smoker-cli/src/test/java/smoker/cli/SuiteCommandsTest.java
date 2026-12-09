package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The {@code before} and {@code after} commands of a suite (WP-13, R-63). */
public class SuiteCommandsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final BooleanSupplier NO = new BooleanSupplier() {
        @Override
        public boolean getAsBoolean() {
            return false;
        }
    };

    private static String q(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private SuiteFile suite(String commands) throws Exception {
        Path root = tmp.getRoot().toPath();
        Files.write(root.resolve("a.json"), "{\"schemaVersion\": 2, \"name\": \"a\", \"steps\": []}".getBytes(StandardCharsets.UTF_8));
        Path f = root.resolve("suite.json");
        Files.write(f, ("{\"app\": \"x\", " + commands + " \"scenarios\": [\"a.json\"]}").getBytes(StandardCharsets.UTF_8));
        return SuiteFile.read(f);
    }

    private Path logs() throws Exception {
        Path d = tmp.getRoot().toPath().resolve("logs");
        Files.createDirectories(d);
        return d;
    }

    @Test
    public void beforeRunsInSequenceAndStopsAtTheFirstFailure() throws Exception {
        Path m1 = tmp.getRoot().toPath().resolve("m1");
        Path m3 = tmp.getRoot().toPath().resolve("m3");
        SuiteFile s = suite("\"before\": [{\"command\": " + q(FakeCommand.line("touch", m1.toString())) + "},"
                + " {\"command\": " + q(FakeCommand.line("exit", "1")) + "},"
                + " {\"command\": " + q(FakeCommand.line("touch", m3.toString())) + "}],");
        SuiteCommands c = new SuiteCommands(s, logs(), new Object());
        assertFalse(c.before(NO, NO));
        assertTrue(Files.exists(m1));
        assertFalse(Files.exists(m3));
        assertEquals(1, c.errors().size());
        assertTrue(c.errors().get(0), c.errors().get(0).startsWith("before[2]: exit code 1; see before-2.log"));
        assertTrue(Files.exists(logs().resolve("before-2.log")));
    }

    @Test
    public void aStopRequestBeforeTheSecondCommandEndsWithTrue() throws Exception {
        Path m1 = tmp.getRoot().toPath().resolve("m1");
        Path m2 = tmp.getRoot().toPath().resolve("m2");
        SuiteFile s = suite("\"before\": [{\"command\": " + q(FakeCommand.line("touch", m1.toString())) + "},"
                + " {\"command\": " + q(FakeCommand.line("touch", m2.toString())) + "}],");
        SuiteCommands c = new SuiteCommands(s, logs(), new Object());
        final Path flag = m1;
        BooleanSupplier stopRequested = new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return Files.exists(flag);
            }
        };
        assertTrue(c.before(stopRequested, NO));
        assertTrue(Files.exists(m1));
        assertFalse(Files.exists(m2));
        assertTrue(c.errors().isEmpty());
    }

    @Test
    public void aBackgroundCommandWithReadyPortWaitsForThePort() throws Exception {
        ServerSocket server = new ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"));
        try {
            SuiteFile s = suite("\"before\": [{\"command\": " + q(FakeCommand.line("sleep", "30000"))
                    + ", \"background\": true, \"readyPort\": " + server.getLocalPort() + ", \"readyTimeoutS\": 5}],");
            SuiteCommands c = new SuiteCommands(s, logs(), new Object());
            assertTrue(c.before(NO, NO));
            assertTrue(c.errors().isEmpty());
            c.stopBackground(killer());
        } finally {
            server.close();
        }
    }

    @Test
    public void aBackgroundCommandThatCannotBeReadyFails() throws Exception {
        ServerSocket probe = new ServerSocket(0);
        int port = probe.getLocalPort();
        probe.close();
        SuiteFile s = suite("\"before\": [{\"command\": " + q(FakeCommand.line("exit", "0"))
                + ", \"background\": true, \"readyPort\": " + port + ", \"readyTimeoutS\": 2}],");
        SuiteCommands c = new SuiteCommands(s, logs(), new Object());
        assertFalse(c.before(NO, NO));
        assertTrue(c.errors().get(0), c.errors().get(0).startsWith("before[1]: port " + port + " did not open"));
    }

    @Test
    public void aBackgroundCommandIsRefusedWhileStopping() throws Exception {
        SuiteFile s = suite("\"before\": [{\"command\": " + q(FakeCommand.line("sleep", "30000")) + ", \"background\": true}],");
        SuiteCommands c = new SuiteCommands(s, logs(), new Object());
        BooleanSupplier yes = new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return true;
            }
        };
        assertFalse(c.before(NO, yes));
        assertEquals("before[1]: not started: the CLI was stopped", c.errors().get(0));
    }

    @Test
    public void afterRunsEachCommandAlsoAfterAFailure() throws Exception {
        Path m2 = tmp.getRoot().toPath().resolve("m2");
        SuiteFile s = suite("\"after\": [{\"command\": " + q(FakeCommand.line("exit", "1")) + "},"
                + " {\"command\": " + q(FakeCommand.line("touch", m2.toString())) + "}],");
        SuiteCommands c = new SuiteCommands(s, logs(), new Object());
        c.after();
        assertTrue(Files.exists(m2));
        assertEquals(1, c.errors().size());
        assertTrue(c.errors().get(0), c.errors().get(0).startsWith("after[1]: exit code 1; see after-1.log"));
        assertTrue(Files.exists(logs().resolve("after-2.log")));
    }

    @Test
    public void stopBackgroundStopsALivingProcess() throws Exception {
        SuiteFile s = suite("\"before\": [{\"command\": " + q(FakeCommand.line("sleep", "60000")) + ", \"background\": true}],");
        SuiteCommands c = new SuiteCommands(s, logs(), new Object());
        assertTrue(c.before(NO, NO));
        final AtomicInteger stops = new AtomicInteger();
        final Process[] seen = new Process[1];
        c.stopBackground(new SuiteRunner.Stopper() {
            @Override
            public boolean stopTree(Process p) {
                stops.incrementAndGet();
                seen[0] = p;
                p.destroyForcibly();
                return true;
            }
        });
        assertEquals(1, stops.get());
        seen[0].waitFor();
        assertFalse(seen[0].isAlive());
        assertTrue(c.errors().isEmpty());
    }

    @Test
    public void stopBackgroundReportsATreeThatCannotBeStopped() throws Exception {
        SuiteFile s = suite("\"before\": [{\"command\": " + q(FakeCommand.line("sleep", "60000")) + ", \"background\": true}],");
        SuiteCommands c = new SuiteCommands(s, logs(), new Object());
        assertTrue(c.before(NO, NO));
        c.stopBackground(new SuiteRunner.Stopper() {
            @Override
            public boolean stopTree(Process p) {
                p.destroyForcibly();
                return false;
            }
        });
        assertEquals(1, c.errors().size());
        assertEquals("cannot stop child processes on Java 8: use an 'after' command", c.errors().get(0));
    }

    private static SuiteRunner.Stopper killer() {
        return new SuiteRunner.Stopper() {
            @Override
            public boolean stopTree(Process p) {
                p.destroyForcibly();
                return true;
            }
        };
    }

    @Test
    public void aBeforeWordOutsideTheCodePageGivesAWarningAndTheCommandRuns() throws Exception {
        Path m1 = tmp.getRoot().toPath().resolve("m1");
        SuiteFile s = suite("\"before\": [{\"command\": " + q(FakeCommand.line("touch", m1.toString(), "\u00c7a\u011fr\u0131")) + "}],");
        java.nio.charset.Charset old = CodePage.testCharset;
        java.io.PrintStream oldOut = System.out;
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        CodePage.testCharset = java.nio.charset.Charset.forName("windows-1252");
        System.setOut(new java.io.PrintStream(buf, true, "UTF-8"));
        try {
            assertTrue(new SuiteCommands(s, logs(), new Object()).before(NO, NO));
        } finally {
            System.setOut(oldOut);
            CodePage.testCharset = old;
        }
        String text = buf.toString("UTF-8");
        assertTrue(text, text.contains("warning: before[1]: the code page windows-1252 of this PC cannot carry the character U+11F in \"\u00c7a\u011fr\u0131\"."));
        assertTrue(Files.exists(m1));
    }
}
