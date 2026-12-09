package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import smoker.core.io.ArgCode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RunningAppTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    static RunningApp.Record record(String session) {
        RunningApp.Record r = new RunningApp.Record();
        r.schemaVersion = 1;
        r.kind = "started";
        r.session = session;
        r.pid = Long.MAX_VALUE; // never a real process (safety rule)
        r.since = "2026-12-08T13:02:11Z";
        return r;
    }

    static Process hold(Path home) throws Exception {
        Files.createDirectories(RunningApp.dir(home));
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(LockChild.class.getName());
        cmd.addAll(ArgCode.encodeArgs(Arrays.asList("holdFile", RunningApp.dir(home).toString(), RunningApp.LOCK)));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String line = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8")).readLine();
        assertEquals("locked", line);
        return p;
    }

    static void free(Process p) throws Exception {
        p.destroyForcibly();
        assertTrue(p.waitFor(30, TimeUnit.SECONDS));
    }

    @Test
    public void noFileIsNone() {
        assertEquals(RunningApp.State.NONE, RunningApp.state(tmp.getRoot().toPath()));
    }

    @Test
    public void aFileAndAHeldLockIsRunning() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, record("s"));
        Process p = hold(home);
        try {
            assertEquals(RunningApp.State.RUNNING, RunningApp.state(home));
            assertTrue(RunningApp.alive(home));
        } finally {
            free(p);
        }
    }

    @Test
    public void aFileAndAFreeLockIsEnded() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, record("s"));
        Process p = hold(home);
        free(p);
        awaitState(home, RunningApp.State.ENDED);
        assertFalse(RunningApp.alive(home));
    }

    /**
     * The state is the expected one soon after the holder is dead. On Windows the system can release the lock of a killed process a moment after
     * {@code waitFor} returns, and a test of the lock in that moment gives an error, which counts as held (final review M-1). So the test
     * waits; a lock that never goes shows the error of the probe.
     */
    static void awaitState(Path home, RunningApp.State expected) throws Exception {
        long end = System.nanoTime() + 10_000_000_000L;
        while (RunningApp.state(home) != expected && System.nanoTime() < end) Thread.sleep(50);
        if (RunningApp.state(home) == expected) return;
        String probe;
        try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(RunningApp.dir(home).resolve(RunningApp.LOCK), java.nio.file.StandardOpenOption.READ)) {
            java.nio.channels.FileLock l = ch.tryLock(0L, Long.MAX_VALUE, true);
            probe = l == null ? "tryLock gave null" : "tryLock gave a lock";
            if (l != null) l.release();
        } catch (Exception e) {
            probe = e.toString();
        }
        assertEquals("the state 10 s after the end of the holder (probe: " + probe + ")", expected, RunningApp.state(home));
    }

    @Test
    public void aFileAndNoLockFileIsEnded() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, record("s"));
        assertEquals(RunningApp.State.ENDED, RunningApp.state(home));
    }

    @Test
    public void aDamagedRecordAndAHeldLockIsRunningWithoutARecord() throws Exception {
        Path home = tmp.getRoot().toPath();
        Files.createDirectories(RunningApp.dir(home));
        Files.write(RunningApp.dir(home).resolve(RunningApp.FILE), "{not json".getBytes(StandardCharsets.UTF_8));
        Process p = hold(home);
        try {
            assertNull(RunningApp.read(home));
            assertEquals(RunningApp.State.RUNNING, RunningApp.state(home));
        } finally {
            free(p);
        }
    }

    @Test
    public void aDamagedRecordAndAFreeLockIsEnded() throws Exception {
        Path home = tmp.getRoot().toPath();
        Files.createDirectories(RunningApp.dir(home));
        Files.write(RunningApp.dir(home).resolve(RunningApp.FILE), "{not json".getBytes(StandardCharsets.UTF_8));
        assertNull(RunningApp.read(home));
        assertEquals(RunningApp.State.ENDED, RunningApp.state(home));
    }

    @Test
    public void aForeignFileInTheFolderChangesNothing() throws Exception {
        Path home = tmp.getRoot().toPath();
        Files.createDirectories(RunningApp.dir(home));
        Files.write(RunningApp.dir(home).resolve("app-output.log"), "x".getBytes(StandardCharsets.UTF_8));
        Files.write(RunningApp.dir(home).resolve("ack.json"), "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals(RunningApp.State.NONE, RunningApp.state(home));
        assertNull(RunningApp.read(home));
    }

    @Test
    public void writeThenReadGivesTheSameRecord() throws Exception {
        Path home = tmp.getRoot().toPath().resolve("Çağrı Ö");
        RunningApp.Record r = record("D:\\smoke\\p2");
        r.launcher = new RunningApp.Proc();
        r.launcher.pid = Long.MAX_VALUE - 1; // never a real process (safety rule)
        r.launcher.started = "2026-12-08T13:02:05Z";
        r.pidStarted = "2026-12-08T13:02:06Z";
        r.background = new ArrayList<RunningApp.Proc>();
        r.background.add(r.launcher);
        r.name = "Main -application p2.product";
        r.build = "b";
        RunningApp.write(home, r);
        RunningApp.Record x = RunningApp.read(home);
        assertNotNull(x);
        assertEquals(r.session, x.session);
        assertEquals(Long.MAX_VALUE, x.pid);
        assertEquals("started", x.kind);
        assertEquals(Long.MAX_VALUE - 1, x.launcher.pid);
        assertEquals("2026-12-08T13:02:06Z", x.pidStarted);
        assertEquals(1, x.background.size());
        assertEquals("b", x.build);
        assertEquals(1, x.schemaVersion);
        RunningApp.delete(home);
        assertEquals(RunningApp.State.NONE, RunningApp.state(home));
        RunningApp.delete(home);
    }

    @Test
    public void ownsComparesRealPaths() throws Exception {
        Path a = tmp.newFolder("a").toPath();
        Files.createDirectories(a.resolve("sub"));
        RunningApp.Record r = record(a.toRealPath().toString());
        assertTrue(RunningApp.owns(r, a));
        assertTrue(RunningApp.owns(r, a.resolve("sub").resolve("..")));
        assertFalse(RunningApp.owns(r, a.resolve("sub")));
        assertFalse(RunningApp.owns(r, a.resolve("missing")));
        assertFalse(RunningApp.owns(record(a.resolve("missing").toString()), a.resolve("missing")));
        assertFalse(RunningApp.owns(null, a));
        assertFalse(RunningApp.owns(record(null), a));
        Path upper = a.getParent().resolve("A");
        if (Files.exists(upper)) assertTrue(RunningApp.owns(r, upper));
    }

    @Test
    public void aLockFileThatCannotBeReadCountsAsHeld() throws Exception {
        org.junit.Assume.assumeTrue(Files.getFileStore(tmp.getRoot().toPath()).supportsFileAttributeView("posix"));
        org.junit.Assume.assumeFalse("root reads each file", "root".equals(System.getProperty("user.name")));
        Path home = tmp.getRoot().toPath();
        Files.createDirectories(RunningApp.dir(home));
        Path lock = RunningApp.dir(home).resolve(RunningApp.LOCK);
        Files.write(lock, new byte[0]);
        Files.setPosixFilePermissions(lock, java.util.Collections.<java.nio.file.attribute.PosixFilePermission>emptySet());
        try {
            assertTrue("a read error is not an end", RunningApp.alive(home));
        } finally {
            Files.setPosixFilePermissions(lock, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        }
        assertFalse(RunningApp.alive(home));
    }

    @Test
    public void aHeldLockWithoutAFileIsHeldWithoutARecord() throws Exception {
        Path home = tmp.getRoot().toPath();
        Process p = hold(home);
        try {
            assertEquals(RunningApp.State.HELD_NO_RECORD, RunningApp.state(home));
            assertTrue(RunningApp.State.HELD_NO_RECORD.holds());
            assertTrue(RunningApp.State.RUNNING.holds());
            assertFalse(RunningApp.State.ENDED.holds());
            assertFalse(RunningApp.State.NONE.holds());
        } finally {
            free(p);
        }
        awaitState(home, RunningApp.State.NONE);
    }
}
