package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import smoker.core.io.Json;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class MachineLockTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static MachineLock.Waiter info(String session, String origin) {
        MachineLock.Waiter w = new MachineLock.Waiter();
        w.session = session;
        w.origin = origin;
        w.since = System.currentTimeMillis();
        return w;
    }

    private static int filesIn(Path folder) throws Exception {
        if (!Files.isDirectory(folder)) return 0;
        try (java.util.stream.Stream<Path> s = Files.list(folder)) {
            return (int) s.count();
        }
    }

    @Test
    public void theDefaultHomeIsBelowUserHome() {
        assertEquals(Paths.get(System.getProperty("user.home"), ".smoker").toAbsolutePath(), MachineLock.home(null));
        Path x = MachineLock.home("x/../y");
        assertTrue(x.isAbsolute());
        assertEquals(Paths.get("y").toAbsolutePath().normalize(), x);
    }

    @Test
    public void takeMakesTheHomeAndHoldsTheLock() throws Exception {
        Path home = tmp.getRoot().toPath().resolve("new/home");
        Closeable c = MachineLock.take(home, 0, null, null);
        assertTrue(MachineLock.isHeld(home));
        c.close();
        assertFalse(MachineLock.isHeld(home));
        assertTrue(Files.isRegularFile(home.resolve(MachineLock.FILE)));
    }

    @Test
    public void aSecondTakeInTheSameJvmIsBusyAfterTheWindow() throws Exception {
        Path home = tmp.getRoot().toPath();
        Closeable c = MachineLock.take(home, 0, null, null);
        try {
            long t = System.nanoTime();
            try {
                MachineLock.take(home, 0, null, null);
                fail("busy");
            } catch (MachineLock.Busy e) {
                long ms = (System.nanoTime() - t) / 1000000L;
                assertTrue("took " + ms, ms >= 2000 && ms < 4000);
            }
        } finally {
            c.close();
        }
    }

    @Test
    public void aLockOfAChildProcessIsBusyAndAKilledChildFreesIt() throws Exception {
        Path home = tmp.getRoot().toPath();
        Process p = child("holdFile", home.toString(), MachineLock.FILE);
        try {
            assertEquals("locked", firstLine(p));
            try {
                MachineLock.take(home, 0, null, null);
                fail("busy");
            } catch (MachineLock.Busy e) {
                // expected
            }
            p.destroyForcibly();
            assertTrue(p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS));
            MachineLock.take(home, 0, null, null).close();
        } finally {
            p.destroyForcibly();
        }
    }

    @Test
    public void aLockTestDuringTheWindowDoesNotMakeBusy() throws Exception {
        final Path home = tmp.getRoot().toPath();
        final AtomicBoolean stop = new AtomicBoolean();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!stop.get()) MachineLock.isHeld(home);
            }
        });
        t.start();
        try {
            MachineLock.take(home, 0, null, null).close();
        } finally {
            Thread.sleep(1000);
            stop.set(true);
            t.join();
        }
    }

    @Test
    public void theWaitWritesItsFilesAndTakesTheLockAfterTheRelease() throws Exception {
        final Path home = tmp.getRoot().toPath();
        Closeable holder = MachineLock.take(home, 0, null, null);
        final ByteArrayOutputStream buf = new ByteArrayOutputStream();
        final PrintStream log = new PrintStream(buf, true, "UTF-8");
        final AtomicReference<Closeable> got = new AtomicReference<Closeable>();
        final AtomicReference<Throwable> err = new AtomicReference<Throwable>();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    got.set(MachineLock.take(home, 30, info("/s/one", "pipeline 1"), log));
                } catch (Throwable e) {
                    err.set(e);
                }
            }
        });
        t.start();
        try {
            List<MachineLock.Waiter> w = new ArrayList<MachineLock.Waiter>();
            long end = System.nanoTime() + 4000000000L;
            while (w.isEmpty() && System.nanoTime() < end) {
                Thread.sleep(50);
                w = MachineLock.waiting(home);
            }
            assertEquals("one waiter", 1, w.size());
            assertEquals("pipeline 1", w.get(0).origin);
            assertEquals(30, w.get(0).limitS);
            assertEquals("/s/one", w.get(0).session);
        } finally {
            holder.close();
        }
        long t0 = System.nanoTime();
        t.join(5000);
        assertTrue("returns within 2 s of the release", (System.nanoTime() - t0) / 1000000L < 2500);
        assertEquals(null, err.get());
        got.get().close();
        assertEquals(0, filesIn(home.resolve(MachineLock.WAIT)));
        String text = new String(buf.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(text, text.contains("run: the machine is busy; waiting at most 30 s"));
        assertTrue(text, text.matches("(?s).*run: the machine is free after \\d+ s.*"));
    }

    /** Final review I-1: an error of the clean-up of the wait files must not lose the lock (POSIX: a folder without write right). */
    @Test
    public void aDeleteErrorAfterTheWaitKeepsTheLock() throws Exception {
        org.junit.Assume.assumeTrue(java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        final Path home = tmp.getRoot().toPath();
        final Path folder = home.resolve(MachineLock.WAIT);
        Closeable holder = MachineLock.take(home, 0, null, null);
        final AtomicReference<Closeable> got = new AtomicReference<Closeable>();
        final AtomicReference<Throwable> err = new AtomicReference<Throwable>();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    got.set(MachineLock.take(home, 30, info("/s/one", "x"), new PrintStream(new ByteArrayOutputStream())));
                } catch (Throwable e) {
                    err.set(e);
                }
            }
        });
        t.start();
        try {
            long end = System.nanoTime() + 4000000000L;
            while (MachineLock.waiting(home).isEmpty() && System.nanoTime() < end) Thread.sleep(50);
            assertEquals("one waiter", 1, MachineLock.waiting(home).size());
            Files.setPosixFilePermissions(folder, java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x"));
            holder.close();
            t.join(5000);
            assertEquals(null, err.get());
            assertTrue(MachineLock.isHeld(home));
            got.get().close();
            assertFalse(MachineLock.isHeld(home));
        } finally {
            Files.setPosixFilePermissions(folder, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
            t.join();
        }
        assertEquals("the pair stays until the next sweep", 2, filesIn(folder));
        MachineLock.take(home, 0, null, null).close();
        assertEquals(0, filesIn(folder));
    }

    @Test
    public void theWaitFileHasTheWaitLimit() throws Exception {
        final Path home = tmp.getRoot().toPath();
        Closeable holder = MachineLock.take(home, 0, null, null);
        final MachineLock.Waiter i = info("/s/one", "x");
        i.limitS = 99;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    MachineLock.take(home, 3, i, new PrintStream(new ByteArrayOutputStream())).close();
                } catch (Exception e) {
                    // busy expected
                }
            }
        });
        t.start();
        try {
            List<MachineLock.Waiter> w = new ArrayList<MachineLock.Waiter>();
            long end = System.nanoTime() + 4000000000L;
            while (w.isEmpty() && System.nanoTime() < end) {
                Thread.sleep(50);
                w = MachineLock.waiting(home);
            }
            assertEquals("one waiter", 1, w.size());
            assertEquals(3, w.get(0).limitS);
        } finally {
            t.join();
            holder.close();
        }
    }

    @Test
    public void theLimitGivesBusyAfterTheLimitAndNotBefore() throws Exception {
        Path home = tmp.getRoot().toPath();
        Closeable holder = MachineLock.take(home, 0, null, null);
        try {
            long t = System.nanoTime();
            try {
                MachineLock.take(home, 3, info("/s", "o"), new PrintStream(new ByteArrayOutputStream()));
                fail("busy");
            } catch (MachineLock.Busy e) {
                long ms = (System.nanoTime() - t) / 1000000L;
                assertTrue("took " + ms, ms >= 3000 && ms < 5000);
            }
            assertEquals(0, filesIn(home.resolve(MachineLock.WAIT)));
        } finally {
            holder.close();
        }
    }

    @Test
    public void aLimitBelowTheWindowWritesNoWaitFile() throws Exception {
        Path home = tmp.getRoot().toPath();
        Closeable holder = MachineLock.take(home, 0, null, null);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            long t = System.nanoTime();
            try {
                MachineLock.take(home, 1, info("/s", "o"), new PrintStream(buf));
                fail("busy");
            } catch (MachineLock.Busy e) {
                assertTrue((System.nanoTime() - t) / 1000000L >= 2000);
            }
            assertEquals(0, buf.size());
            assertFalse(Files.exists(home.resolve(MachineLock.WAIT)));
        } finally {
            holder.close();
        }
    }

    @Test
    public void aPairWithAFreeLockIsNotCountedAndIsSwept() throws Exception {
        Path home = tmp.getRoot().toPath();
        Path w = home.resolve(MachineLock.WAIT);
        Files.createDirectories(w);
        Json.writeAtomic(w.resolve("wait-0000aaaa.json"), info("/s", "o"));
        Files.write(w.resolve("wait-0000aaaa.lock"), new byte[0]);
        assertTrue(MachineLock.waiting(home).isEmpty());
        MachineLock.take(home, 0, null, null).close();
        assertEquals(0, filesIn(w));
    }

    @Test
    public void waitingIsSortedBySinceAndHasAtMost20() throws Exception {
        Path home = tmp.getRoot().toPath();
        Path w = home.resolve(MachineLock.WAIT);
        Files.createDirectories(w);
        List<Closeable> locks = new ArrayList<Closeable>();
        try {
            for (int i = 0; i < 22; i++) {
                String n = String.format("wait-%08x", 100 - i);
                locks.add(SessionRuns.lock(w, n + ".lock", 0));
                MachineLock.Waiter x = info("/s" + i, "o");
                x.since = 1000 + i;
                Json.writeAtomic(w.resolve(n + ".json"), x);
            }
            List<MachineLock.Waiter> got = MachineLock.waiting(home);
            assertEquals(20, got.size());
            for (int i = 1; i < got.size(); i++) assertTrue(got.get(i - 1).since < got.get(i).since);
        } finally {
            for (Closeable c : locks) c.close();
        }
    }

    @Test
    public void aHomeWithABlankAndANonAsciiCharacter() throws Exception {
        Path home = tmp.getRoot().toPath().resolve("Çağrı Ö").resolve(".smoker");
        MachineLock.take(home, 0, null, null).close();
        Closeable c = MachineLock.take(home, 0, null, null);
        assertTrue(MachineLock.isHeld(home));
        c.close();
        Path w = home.resolve(MachineLock.WAIT);
        Files.createDirectories(w);
        Closeable l = SessionRuns.lock(w, "wait-0000bbbb.lock", 0);
        try {
            Json.writeAtomic(w.resolve("wait-0000bbbb.json"), info("/s", "o"));
            assertEquals(1, MachineLock.waiting(home).size());
        } finally {
            l.close();
        }
    }

    // ---- the running application (WP-15, R-83) ----------------------------------------------

    private static final class Cleaner implements RunningApp.CleanUp {
        final List<RunningApp.Record> seen = new ArrayList<RunningApp.Record>();
        RuntimeException fail;

        @Override
        public void run(Path home, RunningApp.Record r, PrintStream log) {
            seen.add(r);
            if (fail != null) throw fail;
        }
    }

    private static PrintStream sink(ByteArrayOutputStream b) throws Exception {
        return new PrintStream(b, true, "UTF-8");
    }

    @Test
    public void aFreshJobIsBusyWhileAnApplicationRuns() throws Exception {
        Path home = tmp.getRoot().toPath();
        Path session = tmp.newFolder("s").toPath();
        RunningApp.write(home, RunningAppTest.record(session.toString()));
        Process p = RunningAppTest.hold(home);
        try {
            try {
                MachineLock.take(home, 0, null, null, MachineLock.Use.FRESH, tmp.newFolder("o").toPath(), new Cleaner(), "run");
                fail("busy");
            } catch (MachineLock.AppBusy e) {
                assertEquals("the machine is busy: an application is running (" + session + ")", e.getMessage());
            }
            assertFalse(MachineLock.isHeld(home));
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aDamagedRecordShowsAnUnknownSession() throws Exception {
        Path home = tmp.getRoot().toPath();
        Files.createDirectories(RunningApp.dir(home));
        Files.write(RunningApp.dir(home).resolve(RunningApp.FILE), "{x".getBytes(StandardCharsets.UTF_8));
        Process p = RunningAppTest.hold(home);
        try {
            try {
                MachineLock.take(home, 0, null, null, MachineLock.Use.FRESH, null, new Cleaner(), "run");
                fail("busy");
            } catch (MachineLock.AppBusy e) {
                assertEquals("the machine is busy: an application is running (unknown session)", e.getMessage());
            }
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aFreshJobWithWaitRunsAfterTheLockIsFree() throws Exception {
        final Path home = tmp.getRoot().toPath();
        RunningApp.write(home, RunningAppTest.record("x"));
        final Process p = RunningAppTest.hold(home);
        final Cleaner cleaner = new Cleaner();
        final AtomicBoolean seenWait = new AtomicBoolean();
        Thread helper = new Thread() {
            @Override
            public void run() {
                try {
                    Thread.sleep(3000);
                    seenWait.set(MachineLock.waiting(home).size() == 1);
                    p.destroyForcibly();
                } catch (Exception e) {
                    // the test fails on the flag
                }
            }
        };
        long t0 = System.nanoTime();
        helper.start();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        Closeable c = MachineLock.take(home, 30, info("s", "o"), sink(b), MachineLock.Use.FRESH, null, cleaner, "run");
        try {
            long ms = (System.nanoTime() - t0) / 1000000L;
            assertTrue("took " + ms, ms >= 3000);
            assertTrue(MachineLock.isHeld(home));
        } finally {
            c.close();
            RunningAppTest.free(p);
        }
        helper.join();
        assertTrue(seenWait.get());
        assertEquals(1, cleaner.seen.size());
        assertEquals(RunningApp.State.NONE, RunningApp.state(home));
        assertEquals(0, MachineLock.waiting(home).size());
    }

    @Test
    public void aJobThatWaitsSweepsTheStaleWaitFiles() throws Exception {
        final Path home = tmp.getRoot().toPath();
        Path wait = home.resolve(MachineLock.WAIT);
        Files.createDirectories(wait);
        Files.write(wait.resolve("wait-deadbeef.json"), "{}".getBytes(StandardCharsets.UTF_8));
        Files.write(wait.resolve("wait-deadbeef.lock"), new byte[0]);
        final Process p = child("holdFile", home.toString(), MachineLock.FILE);
        assertEquals("locked", firstLine(p));
        Thread helper = new Thread() {
            @Override
            public void run() {
                try {
                    Thread.sleep(2500);
                    p.destroyForcibly();
                } catch (Exception e) {
                    // ignore
                }
            }
        };
        helper.start();
        Closeable c = MachineLock.take(home, 30, info("s", "o"), sink(new ByteArrayOutputStream()));
        try {
            assertEquals(0, filesIn(wait));
        } finally {
            c.close();
            p.destroyForcibly();
        }
        helper.join();
    }

    @Test
    public void aForeignFileInTheAppFolderKeepsTheStateRunning() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, RunningAppTest.record("x"));
        Files.write(RunningApp.dir(home).resolve("app-output.log"), "x".getBytes(StandardCharsets.UTF_8));
        Process p = RunningAppTest.hold(home);
        try {
            assertEquals(RunningApp.State.RUNNING, RunningApp.state(home));
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aRunningJobOfTheOwnerPasses() throws Exception {
        Path home = tmp.getRoot().toPath();
        Path session = tmp.newFolder("s").toPath();
        RunningApp.write(home, RunningAppTest.record(session.toRealPath().toString()));
        Process p = RunningAppTest.hold(home);
        try {
            Closeable c = MachineLock.take(home, 0, null, null, MachineLock.Use.RUNNING, session, new Cleaner(), "run");
            assertTrue(MachineLock.isHeld(home));
            c.close();
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aRunningJobOfAnotherSessionGetsNoRunningApp() throws Exception {
        Path home = tmp.getRoot().toPath();
        Path session = tmp.newFolder("s").toPath();
        RunningApp.write(home, RunningAppTest.record(session.toRealPath().toString()));
        Process p = RunningAppTest.hold(home);
        try {
            try {
                MachineLock.take(home, 0, null, null, MachineLock.Use.RUNNING, tmp.newFolder("other").toPath(), new Cleaner(), "run");
                fail("no app");
            } catch (MachineLock.NoRunningApp e) {
                assertEquals("no running application of this session", e.getMessage());
            }
            assertFalse(MachineLock.isHeld(home));
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aRunningJobWithNoApplicationGetsNoRunningApp() throws Exception {
        Path home = tmp.getRoot().toPath();
        try {
            MachineLock.take(home, 0, null, null, MachineLock.Use.RUNNING, tmp.getRoot().toPath(), new Cleaner(), "run");
            fail("no app");
        } catch (MachineLock.NoRunningApp e) {
            // expected
        }
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void anEndedApplicationIsCleanedUpFirst() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, RunningAppTest.record("S1"));
        Cleaner cleaner = new Cleaner();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        Closeable c = MachineLock.take(home, 0, null, sink(b), MachineLock.Use.FRESH, null, cleaner, "record");
        assertEquals(1, cleaner.seen.size());
        assertEquals("S1", cleaner.seen.get(0).session);
        assertTrue(b.toString("UTF-8"), b.toString("UTF-8").contains("record: clean-up of the ended application of S1"));
        assertFalse(Files.exists(RunningApp.dir(home).resolve(RunningApp.FILE)));
        assertTrue(MachineLock.isHeld(home));
        c.close();
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void anEndedApplicationIsCleanedUpAlsoForARunningJob() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, RunningAppTest.record("S1"));
        Cleaner cleaner = new Cleaner();
        try {
            MachineLock.take(home, 0, null, sink(new ByteArrayOutputStream()), MachineLock.Use.RUNNING, tmp.getRoot().toPath(), cleaner, "run");
            fail("no app");
        } catch (MachineLock.NoRunningApp e) {
            // expected
        }
        assertEquals(1, cleaner.seen.size());
        assertFalse(Files.exists(RunningApp.dir(home).resolve(RunningApp.FILE)));
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void anErrorOfTheCleanUpDoesNotStopTheCommand() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, RunningAppTest.record("S1"));
        Cleaner cleaner = new Cleaner();
        cleaner.fail = new IllegalStateException("boom");
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        Closeable c = MachineLock.take(home, 0, null, sink(b), MachineLock.Use.FRESH, null, cleaner, "run");
        assertTrue(b.toString("UTF-8"), b.toString("UTF-8").contains("boom"));
        assertFalse(Files.exists(RunningApp.dir(home).resolve(RunningApp.FILE)));
        c.close();
        assertFalse(MachineLock.isHeld(home));
    }

    @Test
    public void controlPassesWhileAnApplicationRuns() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, RunningAppTest.record("x"));
        Process p = RunningAppTest.hold(home);
        try {
            Closeable c = MachineLock.take(home, 0, null, null, MachineLock.Use.CONTROL, null, new Cleaner(), "app");
            assertTrue(MachineLock.isHeld(home));
            c.close();
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aHomeWithABlankAndANonAsciiCharacterHoldsARunningApp() throws Exception {
        Path home = tmp.getRoot().toPath().resolve(TestNames.blankAndNonAscii());
        RunningApp.write(home, RunningAppTest.record("x"));
        Process p = RunningAppTest.hold(home);
        try {
            assertEquals(RunningApp.State.RUNNING, RunningApp.state(home));
            try {
                MachineLock.take(home, 0, null, null, MachineLock.Use.FRESH, null, new Cleaner(), "run");
                fail("busy");
            } catch (MachineLock.AppBusy e) {
                assertTrue(e.getMessage(), e.getMessage().contains("(x)"));
            }
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void anApplicationThatHoldsItsLockAgainAfterTheFirstLookIsNotCleanedUp() throws Exception {
        Path home = tmp.getRoot().toPath();
        RunningApp.write(home, RunningAppTest.record("S1"));
        final Closeable[] held = new Closeable[1];
        MachineLock.afterEndedSeen = new Runnable() {
            @Override
            public void run() {
                try {
                    held[0] = SessionRuns.lock(RunningApp.dir(home), RunningApp.LOCK, 0);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        Cleaner cleaner = new Cleaner();
        try {
            MachineLock.take(home, 0, null, sink(new ByteArrayOutputStream()), MachineLock.Use.FRESH, null, cleaner, "run");
            fail("busy");
        } catch (MachineLock.AppBusy e) {
            // a lock that was free for one look and held again: the application lives
        } finally {
            MachineLock.afterEndedSeen = null;
            if (held[0] != null) held[0].close();
        }
        assertEquals("no clean-up", 0, cleaner.seen.size());
        assertTrue("the record stays", Files.exists(RunningApp.dir(home).resolve(RunningApp.FILE)));
    }

    @Test
    public void aLockHeldWithoutARecordThatGoesAfterTheFirstLookDoesNotBlockTheJob() throws Exception {
        Path home = tmp.getRoot().toPath();
        final Process p = RunningAppTest.hold(home);
        MachineLock.afterEndedSeen = new Runnable() {
            @Override
            public void run() {
                try {
                    RunningAppTest.free(p);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        try {
            Closeable c = MachineLock.take(home, 0, null, sink(new ByteArrayOutputStream()), MachineLock.Use.FRESH, null, new Cleaner(), "run");
            c.close();
        } finally {
            MachineLock.afterEndedSeen = null;
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aFreshJobThatWaitsDoesNotTakeTheMachineLockWhileAnApplicationRuns() throws Exception {
        final Path home = tmp.getRoot().toPath();
        RunningApp.write(home, RunningAppTest.record("S1"));
        Process p = RunningAppTest.hold(home);
        final AtomicReference<Closeable> got = new AtomicReference<Closeable>();
        Thread waiter = new Thread() {
            @Override
            public void run() {
                try {
                    got.set(MachineLock.take(home, 20, info("w", "o"), sink(new ByteArrayOutputStream()), MachineLock.Use.FRESH, null,
                            new Cleaner(), "run"));
                } catch (Exception e) {
                    // the test fails on its asserts
                }
            }
        };
        try {
            waiter.start();
            Thread.sleep(300); // the wait has begun
            int tries = 0;
            int busy = 0;
            long end = System.nanoTime() + 2_200_000_000L; // four polls of the waiter
            while (System.nanoTime() < end) {
                tries++;
                try {
                    SessionRuns.lock(home, MachineLock.FILE, 0).close();
                } catch (SessionRuns.InUse e) {
                    busy++;
                }
            }
            assertTrue(tries > 100);
            assertEquals("the waiter never holds machine.lock while the application runs", 0, busy);
        } finally {
            RunningAppTest.free(p);
            waiter.join(30000);
            if (got.get() != null) got.get().close();
        }
        assertTrue("the waiter got the machine after the application ended", got.get() != null);
    }

    private static Process child(String... args) throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(LockChild.class.getName());
        for (String a : args) cmd.add(a);
        return new ProcessBuilder(cmd).redirectErrorStream(true).start();
    }

    private static String firstLine(Process p) throws Exception {
        return new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8")).readLine();
    }

    @Test
    public void aFreshJobIsBusyWhileALockIsHeldWithoutARecord() throws Exception {
        Path home = tmp.getRoot().toPath();
        Process p = RunningAppTest.hold(home);
        try {
            try {
                MachineLock.take(home, 0, null, null, MachineLock.Use.FRESH, tmp.newFolder("o").toPath(), new Cleaner(), "run");
                fail("busy");
            } catch (MachineLock.AppBusy e) {
                assertEquals("the machine is busy: an application is running (no record of its session)", e.getMessage());
            }
            assertFalse(MachineLock.isHeld(home));
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aFreshJobThatWaitsStaysBusyWhileALockIsHeldWithoutARecord() throws Exception {
        Path home = tmp.getRoot().toPath();
        Process p = RunningAppTest.hold(home);
        try {
            try {
                MachineLock.take(home, 3, info("/s/o", "t"), new PrintStream(new ByteArrayOutputStream(), true), MachineLock.Use.FRESH,
                        tmp.newFolder("o").toPath(), new Cleaner(), "run");
                fail("busy");
            } catch (MachineLock.AppBusy e) {
                assertEquals("the machine is busy: an application is running (no record of its session)", e.getMessage());
            }
        } finally {
            RunningAppTest.free(p);
        }
    }

    @Test
    public void aRunningJobGetsNoRunningAppWhileALockIsHeldWithoutARecord() throws Exception {
        Path home = tmp.getRoot().toPath();
        Process p = RunningAppTest.hold(home);
        try {
            try {
                MachineLock.take(home, 0, null, null, MachineLock.Use.RUNNING, tmp.newFolder("o").toPath(), new Cleaner(), "run");
                fail("no app");
            } catch (MachineLock.NoRunningApp e) {
                assertEquals("no running application of this session", e.getMessage());
            }
            assertFalse(MachineLock.isHeld(home));
        } finally {
            RunningAppTest.free(p);
        }
    }
}
