package smoker.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The call of the agent: idle, leave, stop and the state (WP-15, R-80). */
public class AgentStateTest {

    private static final String ID1 = "1111111111111111111111111111111111111111111111111111111111111111";
    private static final String ID2 = "2222222222222222222222222222222222222222222222222222222222222222";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path ack;
    private Path appLock;

    @Before
    public void before() throws Exception {
        AgentState.resetForTest();
        ack = tmp.getRoot().toPath().resolve("ack.json");
        appLock = tmp.getRoot().toPath().resolve("app.lock");
        // an AWT-EventQueue thread exists
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
            }
        });
    }

    @After
    public void after() {
        AgentState.resetForTest();
    }

    private AgentConfig cfg(String... kv) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("ack", ack.toString());
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return AgentConfig.fromMap(m, "test");
    }

    private AgentConfig idle(String... kv) {
        String[] all = new String[kv.length + 4];
        all[0] = "mode";
        all[1] = "idle";
        all[2] = "appLock";
        all[3] = appLock.toString();
        System.arraycopy(kv, 0, all, 4, kv.length);
        return cfg(all);
    }

    private AgentConfig play(String... kv) {
        String[] all = new String[kv.length + 4];
        all[0] = "mode";
        all[1] = "play";
        all[2] = "scenario.1";
        all[3] = "a.json";
        System.arraycopy(kv, 0, all, 4, kv.length);
        return cfg(all);
    }

    private JsonObject answer() throws Exception {
        assertTrue("no answer file", Files.exists(ack));
        JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(ack), StandardCharsets.UTF_8)).getAsJsonObject();
        Files.delete(ack);
        return o;
    }

    private boolean lockIsHeld() throws Exception {
        FileChannel ch = FileChannel.open(appLock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock l = ch.tryLock();
            if (l != null) {
                l.release();
                return false;
            }
            return true;
        } catch (OverlappingFileLockException e) {
            return true;
        } finally {
            ch.close();
        }
    }

    @Test
    public void idleFromNoneTakesTheLock() throws Exception {
        AgentState.call(idle(), false);
        JsonObject a = answer();
        assertTrue(a.get("ok").getAsBoolean());
        assertEquals("idle", a.get("state").getAsString());
        assertEquals(AgentState.State.IDLE, AgentState.state());
        assertTrue(lockIsHeld());
    }

    @Test
    public void idleTwoTimesAnswersIdle() throws Exception {
        AgentState.call(idle(), false);
        answer();
        AgentState.call(idle(), false);
        JsonObject a = answer();
        assertTrue(a.get("ok").getAsBoolean());
        assertEquals("idle", a.get("state").getAsString());
    }

    @Test
    public void idleAgainWithAnotherLockPathIsRefused() throws Exception {
        AgentState.call(idle(), false);
        answer();
        Path other = tmp.getRoot().toPath().resolve("other").resolve("app.lock");
        Files.createDirectories(other.getParent());
        AgentState.call(cfg("mode", "idle", "appLock", other.toString()), false);
        JsonObject a = answer();
        assertFalse("a connection from a second home gets no record that holds no lock", a.get("ok").getAsBoolean());
        assertTrue(a.get("error").getAsString(), a.get("error").getAsString().contains("held for another lock file: " + appLock));
        assertEquals(AgentState.State.IDLE, AgentState.state());
        assertTrue(lockIsHeld());
    }

    @Test
    public void idleTakesTheLockThatAnotherHolderFreesWithinAMoment() throws Exception {
        final FileChannel ch = FileChannel.open(appLock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        final FileLock l = ch.tryLock();
        assertTrue(l != null);
        Thread t = new Thread() {
            @Override
            public void run() {
                try {
                    Thread.sleep(100);
                    l.release();
                    ch.close();
                } catch (Exception e) {
                    // the test fails on its asserts
                }
            }
        };
        t.start();
        AgentState.call(idle(), false);
        t.join();
        JsonObject a = answer();
        assertTrue(a.toString(), a.get("ok").getAsBoolean());
        assertEquals(AgentState.State.IDLE, AgentState.state());
    }

    @Test
    public void idleWithoutASwingThreadIsRefused() throws Exception {
        AgentState.swingThreadTest = new Callable<Boolean>() {
            public Boolean call() {
                return Boolean.FALSE;
            }
        };
        AgentState.call(idle(), false);
        JsonObject a = answer();
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("the process has no Swing event thread", a.get("error").getAsString());
        assertEquals(AgentState.State.NONE, AgentState.state());
        assertFalse(lockIsHeld());
    }

    @Test
    public void hasSwingThreadIsTrueAfterAnInvokeLater() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
            }
        });
        assertTrue(AgentState.hasSwingThread());
    }

    @Test
    public void aJobCallFromNoneIsRefused() throws Exception {
        AgentState.call(play("stay", "true"), false);
        JsonObject a = answer();
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("the agent is not connected", a.get("error").getAsString());
    }

    @Test
    public void aSecondCallDuringAJobIsRefused() throws Exception {
        AgentState.call(idle(), false);
        answer();
        assertTrue(AgentState.beginJob(new Runnable() {
            public void run() {
            }
        }));
        AgentState.call(play("stay", "true"), false);
        JsonObject a = answer();
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("a job is in progress", a.get("error").getAsString());
        AgentState.call(idle(), false);
        assertEquals("a job is in progress", answer().get("error").getAsString());
    }

    @Test
    public void aPlayCallWithoutStayIsRefusedInAgentmain() throws Exception {
        AgentState.call(idle(), false);
        answer();
        AgentState.call(play(), false);
        JsonObject a = answer();
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("a job without stay cannot come through an attach call", a.get("error").getAsString());
    }

    @Test
    public void endJobGoesBackToIdle() throws Exception {
        AgentState.call(idle(), false);
        answer();
        assertTrue(AgentState.beginJob(null));
        assertEquals(AgentState.State.JOB, AgentState.state());
        AgentState.endJob();
        assertEquals(AgentState.State.IDLE, AgentState.state());
        assertTrue(lockIsHeld());
    }

    @Test
    public void anotherAgentIdIsRefusedForIdleAndForAJob() throws Exception {
        AgentState.call(idle("agentId", ID1), false);
        assertTrue(answer().get("ok").getAsBoolean());
        AgentState.call(idle("agentId", ID2), false);
        JsonObject a = answer();
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("the application has another version of the agent. End the application and start it again.",
                a.get("error").getAsString());
        AgentState.call(play("stay", "true", "agentId", ID2), false);
        assertEquals("the application has another version of the agent. End the application and start it again.",
                answer().get("error").getAsString());
    }

    @Test
    public void leaveAndStopPassWithAnotherAgentId() throws Exception {
        AgentState.call(idle("agentId", ID1), false);
        answer();
        AgentState.call(cfg("mode", "leave", "agentId", ID2), false);
        assertTrue(answer().get("ok").getAsBoolean());
        AgentState.call(cfg("mode", "stop", "agentId", ID2), false);
        // state NONE: stop answers ok false, with the not-connected text and not the version text
        JsonObject a = answer();
        assertFalse(a.get("ok").getAsBoolean());
        assertEquals("the agent is not connected", a.get("error").getAsString());
    }

    @Test
    public void leaveReleasesTheLock() throws Exception {
        AgentState.call(idle(), false);
        answer();
        AgentState.call(cfg("mode", "leave"), false);
        assertTrue(answer().get("ok").getAsBoolean());
        assertFalse(lockIsHeld());
        assertEquals(AgentState.State.NONE, AgentState.state());
    }

    @Test
    public void leaveDuringAJobRunsTheAbortAndReleasesTheLock() throws Exception {
        AgentState.call(idle(), false);
        answer();
        final AtomicInteger ran = new AtomicInteger();
        AgentState.beginJob(new Runnable() {
            public void run() {
                ran.incrementAndGet();
            }
        });
        AgentState.call(cfg("mode", "leave"), false);
        assertTrue(answer().get("ok").getAsBoolean());
        assertEquals(1, ran.get());
        assertFalse(lockIsHeld());
        AgentState.endJob(); // a late end of the job changes nothing
        assertEquals(AgentState.State.NONE, AgentState.state());
    }

    @Test
    public void aLateEndOfAnOldJobDoesNotEndTheNewJob() throws Exception {
        AgentState.call(idle(), false);
        answer();
        Object old = AgentState.beginJobWithToken(null);
        AgentState.call(cfg("mode", "leave"), false);
        answer();
        AgentState.call(idle(), false);
        answer();
        Object current = AgentState.beginJobWithToken(null);
        AgentState.endJob(old);
        assertEquals(AgentState.State.JOB, AgentState.state());
        AgentState.endJob(current);
        assertEquals(AgentState.State.IDLE, AgentState.state());
    }

    @Test
    public void stopAnswersThenStops() throws Exception {
        AgentState.call(idle(), false);
        answer();
        final CountDownLatch exited = new CountDownLatch(1);
        final AtomicBoolean ackExisted = new AtomicBoolean();
        final AtomicInteger code = new AtomicInteger(-1);
        AgentState.exit = new AppStopper.Exit() {
            public void exit(int c) {
                ackExisted.set(Files.exists(ack));
                code.set(c);
                exited.countDown();
            }

            public void halt(int c) {
            }
        };
        AgentState.call(cfg("mode", "stop", "stopTimeoutMs", "100"), false);
        assertTrue("no exit call", exited.await(20, TimeUnit.SECONDS));
        assertEquals(0, code.get());
        assertTrue("the answer file must exist before the exit", ackExisted.get());
    }

    @Test
    public void stopFromIdlePassesWithAnotherAgentId() throws Exception {
        AgentState.call(idle("agentId", ID1), false);
        answer();
        final CountDownLatch exited = new CountDownLatch(1);
        final AtomicInteger code = new AtomicInteger(-1);
        AgentState.exit = new AppStopper.Exit() {
            public void exit(int c) {
                code.set(c);
                exited.countDown();
            }

            public void halt(int c) {
            }
        };
        AgentState.call(cfg("mode", "stop", "agentId", ID2, "stopTimeoutMs", "100"), false);
        assertTrue(answer().get("ok").getAsBoolean());
        assertTrue("no exit call", exited.await(20, TimeUnit.SECONDS));
        assertEquals(0, code.get());
    }

    @Test
    public void premainIdleAppliesTheEarlyConditions() throws Exception {
        Locale old = Locale.getDefault();
        String lang = System.getProperty("user.language");
        String country = System.getProperty("user.country");
        try {
            AgentState.call(idle("locale", "tr-TR"), true);
            assertTrue(answer().get("ok").getAsBoolean());
            assertEquals("tr-TR", Locale.getDefault().toLanguageTag());
        } finally {
            Locale.setDefault(old);
            restore("user.language", lang);
            restore("user.country", country);
        }
    }

    @Test
    public void premainIdleNeedsNoSwingThread() throws Exception {
        AgentState.swingThreadTest = new Callable<Boolean>() {
            public Boolean call() {
                return Boolean.FALSE;
            }
        };
        AgentState.call(idle(), true);
        assertTrue(answer().get("ok").getAsBoolean());
    }

    private static void restore(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }
}
