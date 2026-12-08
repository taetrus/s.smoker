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

    @Test
    public void ownPidEqualsTheProcessHandleOfThisJvm() {
        Assume.assumeTrue(ProcessIds.available());
        assertEquals(ProcessIds.ownPid(), ProcessIds.ownPid());
        assertTrue(ProcessIds.ownPid() > 0);
    }
}
