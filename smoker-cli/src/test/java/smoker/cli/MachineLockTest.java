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
}
