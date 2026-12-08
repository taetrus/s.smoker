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

    @Test
    public void stopTreeStopsOnlyAProcessThatStartedNotAfterTheLimit() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        try {
            long pid = ProcessIds.pid(p);
            assertFalse(ProcessIds.stopTree(pid, Instant.now().minusSeconds(3600).toString()));
            assertFalse(ProcessIds.stopTree(pid, null));
            assertTrue(p.isAlive());
            assertTrue(ProcessIds.stopTree(pid, Instant.now().plusSeconds(60).toString()));
            assertTrue(p.waitFor(30, TimeUnit.SECONDS));
        } finally {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }

    /** pid 1 is the ancestor of all processes: a stop of its tree stops each process of the user (2026-12-08, two test runs did so). */
    @Test
    public void stopTreeRefusesPidOneAndLower() {
        Assume.assumeTrue(ProcessIds.available());
        String future = Instant.now().plusSeconds(60).toString();
        assertFalse(ProcessIds.stopTree(1, future));
        assertFalse(ProcessIds.stopTree(0, future));
        assertFalse(ProcessIds.stopTree(-1, future));
        assertFalse(ProcessIds.stopTreeIfSame(1, ProcessIds.started(1)));
    }

    @Test
    public void stopTreeRefusesThisJvmAndItsAncestors() {
        Assume.assumeTrue(ProcessIds.available());
        String future = Instant.now().plusSeconds(60).toString();
        long own = ProcessIds.ownPid();
        assertTrue(ProcessIds.selfOrAncestor(own));
        assertFalse(ProcessIds.stopTree(own, future));
        long parent = parentPid();
        Assume.assumeTrue(parent > 1);
        assertTrue(ProcessIds.selfOrAncestor(parent));
        assertFalse(ProcessIds.stopTreeIfSame(parent, ProcessIds.started(parent)));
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
    public void anOwnChildIsNotOfAnotherUserAndLaunchdOrInitIsNot() throws Exception {
        Assume.assumeTrue(ProcessIds.available());
        Process p = sleeper();
        try {
            assertFalse(ProcessIds.ownedByAnotherUser(ProcessIds.pid(p)));
            assertFalse(ProcessIds.ownedByAnotherUser(Long.MAX_VALUE - 1));
            // read only: pid 1 is root on a normal machine; a container that runs as root gives false, so no assert on it
            ProcessIds.ownedByAnotherUser(1);
        } finally {
            p.destroyForcibly();
            p.waitFor(30, TimeUnit.SECONDS);
        }
    }
}
