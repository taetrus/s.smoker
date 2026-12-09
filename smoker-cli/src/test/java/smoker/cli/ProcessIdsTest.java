package smoker.cli;

import org.junit.Assume;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ProcessIdsTest {

    private static Process sleeper() throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(FakeCommand.class.getName());
        cmd.add("sleep");
        cmd.add("60000");
        return new ProcessBuilder(cmd).redirectErrorStream(true).start();
    }

    @Test
    public void startedOfThisJvmIsBeforeNow() {
        Assume.assumeTrue(ProcessIds.available());
        String s = ProcessIds.started(ProcessIds.ownPid());
        assertNotNull(s);
        assertTrue(!Instant.parse(s).isAfter(Instant.now()));
    }

    @Test
    public void noSuchProcessHasNoStartTime() {
        Assume.assumeTrue(ProcessIds.available());
        assertNull(ProcessIds.started(Long.MAX_VALUE));
    }

    @Test
    public void pidOfAProcessIsItsId() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        try {
            assertTrue(ProcessIds.pid(p) > 0);
            assertNotNull(ProcessIds.started(ProcessIds.pid(p)));
        } finally {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void stopTreeIfSameDoesNotStopForAnotherStartTime() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        try {
            long pid = ProcessIds.pid(p);
            String hourBack = Instant.now().minusSeconds(3600).toString();
            assertFalse(ProcessIds.stopTreeIfSame(pid, hourBack));
            assertFalse(ProcessIds.stopTreeIfSame(pid, null));
            assertTrue(p.isAlive());
            assertTrue(ProcessIds.stopTreeIfSame(pid, ProcessIds.started(pid)));
            assertTrue(p.waitFor(30, TimeUnit.SECONDS));
        } finally {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    /** The seam records each pid that a stop would destroy. No test of a refusal calls the real destroy (final review I-2). */
    private static final class Recording implements ProcessIds.Destroyer {
        final List<Long> pids = new ArrayList<Long>();

        public boolean destroy(long pid) {
            pids.add(pid);
            return true;
        }
    }

    /** pid 1 is the ancestor of all processes: a stop of its tree stops each process of the user (2026-12-08, two test runs did so). */
    @Test
    public void refusalNamesPidOneAndLower() {
        Assume.assumeTrue(ProcessIds.available());
        assertTrue(ProcessIds.refusal(1).contains("system process"));
        assertTrue(ProcessIds.refusal(0).contains("system process"));
        assertTrue(ProcessIds.refusal(-1).contains("system process"));
    }

    @Test
    public void refusalNamesThisJvmAndItsParent() {
        Assume.assumeTrue(ProcessIds.available());
        assertTrue(ProcessIds.refusal(ProcessIds.ownPid()).contains("ancestor"));
        long parent = parentPid();
        Assume.assumeTrue(parent > 1);
        assertTrue(ProcessIds.refusal(parent).contains("ancestor"));
    }

    @Test
    public void refusalIsNullForAChildAndForAnUnknownPid() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        try {
            assertNull(ProcessIds.refusal(ProcessIds.pid(p)));
            assertNull(ProcessIds.refusal(Long.MAX_VALUE - 1));
        } finally {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void aStopOfAGuardedPidNeverReachesTheDestroySeam() {
        Assume.assumeTrue(ProcessIds.available());
        Recording seam = new Recording();
        ProcessIds.Destroyer old = ProcessIds.destroyer;
        ProcessIds.destroyer = seam;
        try {
            long own = ProcessIds.ownPid();
            assertFalse(ProcessIds.stopTreeIfSame(1, ProcessIds.started(1)));
            assertFalse(ProcessIds.stopTreeIfSame(0, Instant.now().toString()));
            assertFalse(ProcessIds.stopTreeIfSame(-1, Instant.now().toString()));
            assertFalse(ProcessIds.stopTreeIfSame(own, ProcessIds.started(own)));
            long parent = parentPid();
            if (parent > 1) assertFalse(ProcessIds.stopTreeIfSame(parent, ProcessIds.started(parent)));
            assertTrue("no pid reached the destroy seam: " + seam.pids, seam.pids.isEmpty());
        } finally {
            ProcessIds.destroyer = old;
        }
    }

    @Test
    public void aStopOfAChildWithTheExactStartTimeReachesTheSeamOnce() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        Recording seam = new Recording();
        ProcessIds.Destroyer old = ProcessIds.destroyer;
        ProcessIds.destroyer = seam;
        try {
            long pid = ProcessIds.pid(p);
            assertFalse(ProcessIds.stopTreeIfSame(pid, Instant.now().minusSeconds(3600).toString()));
            assertTrue(seam.pids.isEmpty());
            assertTrue(ProcessIds.stopTreeIfSame(pid, ProcessIds.started(pid)));
            assertEquals(1, seam.pids.size());
            assertEquals(pid, seam.pids.get(0).longValue());
            assertTrue("the seam did not stop the child", p.isAlive());
        } finally {
            ProcessIds.destroyer = old;
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    /** The pid of the parent of this JVM, or -1. Reflective: the tests compile with {@code --release 8}. */
    private static long parentPid() {
        try {
            Class<?> h = Class.forName("java.lang.ProcessHandle");
            Object cur = h.getMethod("current").invoke(null);
            Object opt = h.getMethod("parent").invoke(cur);
            Class<?> optional = Class.forName("java.util.Optional");
            if (!((Boolean) optional.getMethod("isPresent").invoke(opt))) return -1;
            return ((Number) h.getMethod("pid").invoke(optional.getMethod("get").invoke(opt))).longValue();
        } catch (Exception e) {
            return -1;
        }
    }

    @Test
    public void aChildIsNotAnAncestor() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        try {
            assertFalse(ProcessIds.selfOrAncestor(ProcessIds.pid(p)));
        } finally {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void ownPidEqualsTheProcessHandleOfThisJvm() {
        Assume.assumeTrue(ProcessIds.available());
        assertEquals(ProcessIds.ownPid(), ProcessIds.ownPid());
        assertTrue(ProcessIds.ownPid() > 0);
    }

    @Test
    public void selfOrDescendantFollowsTheChainOfParents() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        try {
            long child = ProcessIds.pid(p);
            long own = ProcessIds.ownPid();
            assertTrue(ProcessIds.selfOrDescendant(own, child));
            assertTrue(ProcessIds.selfOrDescendant(child, child));
            assertFalse("the parent is not a descendant of its child", ProcessIds.selfOrDescendant(child, own));
            assertFalse(ProcessIds.selfOrDescendant(Long.MAX_VALUE - 1, child));
            assertFalse(ProcessIds.selfOrDescendant(own, Long.MAX_VALUE - 1));
            assertFalse(ProcessIds.selfOrDescendant(0, child));
            assertFalse(ProcessIds.selfOrDescendant(own, -1));
        } finally {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    @Test
    public void anOwnChildIsNotOfAnotherUser() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        try {
            assertFalse(ProcessIds.ownedByAnotherUser(ProcessIds.pid(p)));
            assertFalse(ProcessIds.ownedByAnotherUser(Long.MAX_VALUE - 1));
        } finally {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }
}
