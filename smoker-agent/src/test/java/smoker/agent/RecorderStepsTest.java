package smoker.agent;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import smoker.core.io.ScenarioFiles;
import smoker.core.model.Action;
import smoker.core.model.Locator;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Step operations of the recorder: change in place, move, group (WP-06, spec 6 "Events", 7.3, 5.4). */
public class RecorderStepsTest {

    private static final String FILE = "target/recorder-steps-test.json";

    private JFrame frame;
    private JLabel status;
    private Recorder recorder;

    private static AgentConfig recordConfig() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("mode", "record");
        m.put("scenario.1", FILE);
        m.put("screenshots", "off");
        return AgentConfig.fromMap(m, "test");
    }

    @Before
    public void showFrame() throws Exception {
        Assume.assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame = new JFrame("Steps");
                status = new JLabel("idle");
                status.setName("t.status");
                frame.getContentPane().add(status);
                frame.pack();
                frame.setVisible(true);
            }
        });
        recorder = new Recorder(recordConfig(), new Scenario(), new HashMap<String, Snapshot>());
    }

    @After
    public void disposeFrame() throws Exception {
        if (recorder != null) recorder.close();
        if (frame == null) return;
        SwingUtilities.invokeAndWait(new Runnable() {
            public void run() {
                frame.dispose();
            }
        });
    }

    @Test
    public void moveSwapsAndRemovesBothGoldens() throws Exception {
        Step a = addWithSnapshot("a");
        Step b = addWithSnapshot("b");
        Step c = addWithSnapshot("c");
        move(b, -1);
        assertEquals(Arrays.asList(b, a, c), recorder.scenario().steps);
        assertFalse(recorder.hasSnapshot(a));
        assertFalse(recorder.hasSnapshot(b));
        assertTrue(recorder.hasSnapshot(c));
        assertTrue(recorder.goldenRemoved(a));
        assertTrue(recorder.goldenRemoved(b));
        assertFalse(recorder.goldenRemoved(c));
    }

    /** A test that makes many recorders closes each one: a snapshot thread that waits pings the EDT (CI, JRE 8). */
    @Test
    public void closeEndsTheSnapshotThreadOfAPendingStep() throws Exception {
        final Scenario sc = new Scenario();
        sc.quietMs = 60_000;   // the step stays pending: the quiet wait cannot end before close()
        Recorder r = new Recorder(recordConfig(), sc, new HashMap<String, Snapshot>());
        java.lang.reflect.Field f = GoldenBook.class.getDeclaredField("snapshotThread");
        f.setAccessible(true);
        Thread t = (Thread) f.get(r.golden);
        final Recorder fr = r;
        final Step s = onEdt(new Callable<Step>() {
            public Step call() {
                return fr.addForTest(Action.click(textLocator("pending")));
            }
        });
        Thread.sleep(200);
        assertTrue(t.isAlive());
        r.close();
        t.join(2000);
        assertFalse("the snapshot thread ends", t.isAlive());
        assertFalse(r.hasSnapshot(s));
    }

    /** close() comes while the quiet wait waits for its ping: the EDT is busy, so the ping is not answered. */
    @Test
    public void closeEndsTheSnapshotThreadThatWaitsForTheEdt() throws Exception {
        final Scenario sc = new Scenario();
        sc.quietMs = 60_000;
        final Recorder r = new Recorder(recordConfig(), sc, new HashMap<String, Snapshot>());
        java.lang.reflect.Field f = GoldenBook.class.getDeclaredField("snapshotThread");
        f.setAccessible(true);
        Thread t = (Thread) f.get(r.golden);
        onEdt(new Callable<Step>() {
            public Step call() {
                return r.addForTest(Action.click(textLocator("pending")));
            }
        });
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                try {
                    release.await(10, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        try {
            Thread.sleep(300);   // the ping waits 1000 ms
            r.close();
            t.join(2000);
            assertFalse("the snapshot thread ends", t.isAlive());
        } finally {
            release.countDown();
        }
    }

    /** F-44: the snapshot thread takes no golden for a step that the user deleted while it was pending. */
    @Test
    public void aRemovedPendingStepGetsNoGolden() throws Exception {
        recorder.close();
        Scenario sc = new Scenario();
        sc.quietMs = 500;
        recorder = new Recorder(recordConfig(), sc, new HashMap<String, Snapshot>());
        final Step s = add(Action.click(textLocator("gone")));
        remove(s);
        assertFalse(recorder.isPending(s));
        Thread.sleep(1500);
        assertFalse(recorder.hasSnapshot(s));
    }

    /** F-43: a WAIT_FOR that is not pending any more does not hold the snapshots of the steps after it. */
    @Test
    public void aWaitForThatIsNotPendingDoesNotBlockTheNextSnapshot() throws Exception {
        recorder.close();
        Scenario sc = new Scenario();
        sc.quietMs = 100;
        recorder = new Recorder(recordConfig(), sc, new HashMap<String, Snapshot>());
        Locator l = new Locator();
        l.name = "t.status";
        Step wait = add(Action.waitFor(l, "text", "never", 20_000L));
        Thread.sleep(300);   // the snapshot thread polls the condition now
        remove(wait);
        Step next = add(Action.click(textLocator("next")));
        long end = System.currentTimeMillis() + 5000;
        while (!recorder.hasSnapshot(next) && System.currentTimeMillis() < end) Thread.sleep(50);
        assertTrue("the next step has its snapshot", recorder.hasSnapshot(next));
    }

    /** F-42: a save replaces the files, so a stop of the JVM in the middle leaves the old file. A hard link shows it. */
    @Test
    public void aSaveReplacesTheFilesAndDoesNotWriteIntoThem() throws Exception {
        java.nio.file.Path file = Paths.get(FILE);
        java.nio.file.Path[] files = {file, ScenarioFiles.goldenPath(file), file.resolveSibling("recorder-steps-test.lint.json")};
        addWithSnapshot("a");
        recorder.save();
        java.nio.file.Path[] links = new java.nio.file.Path[files.length];
        byte[][] before = new byte[files.length][];
        try {
            for (int i = 0; i < files.length; i++) {
                links[i] = file.resolveSibling("recorder-steps-link-" + i);
                java.nio.file.Files.deleteIfExists(links[i]);
                before[i] = java.nio.file.Files.readAllBytes(files[i]);
                java.nio.file.Files.createLink(links[i], files[i]);
            }
            addWithSnapshot("b");
            recorder.save();
            assertFalse(Arrays.equals(before[0], java.nio.file.Files.readAllBytes(file)));
            for (int i = 0; i < files.length; i++) {
                assertTrue("the old file is whole: " + files[i], Arrays.equals(before[i], java.nio.file.Files.readAllBytes(links[i])));
            }
        } finally {
            for (java.nio.file.Path p : links) if (p != null) java.nio.file.Files.deleteIfExists(p);
        }
    }

    private Step add(final Action a) throws Exception {
        return onEdt(new Callable<Step>() {
            public Step call() {
                return recorder.addForTest(a);
            }
        });
    }

    private void remove(final Step s) throws Exception {
        onEdt(new Callable<Void>() {
            public Void call() {
                recorder.remove(s);
                return null;
            }
        });
    }

    @Test
    public void moveAtTheBorderDoesNothing() throws Exception {
        Step a = addWithSnapshot("a");
        Step b = addWithSnapshot("b");
        move(a, -1);
        move(b, +1);
        assertEquals(Arrays.asList(a, b), recorder.scenario().steps);
        assertTrue(recorder.hasSnapshot(a));
        assertTrue(recorder.hasSnapshot(b));
        assertFalse(recorder.goldenRemoved(a));
    }

    @Test
    public void moveKeepsIdNameAndGroup() throws Exception {
        addWithSnapshot("a");
        Step b = addWithSnapshot("b");
        addWithSnapshot("c");
        b.group = "G";
        String id = b.id;
        String name = b.name;
        move(b, +1);
        assertEquals(id, b.id);
        assertEquals(name, b.name);
        assertEquals("G", b.group);
    }

    @Test
    public void moveBeforeAWaitForRemovesTheGoldenOfTheStepBeforeIt() throws Exception {
        Step a = addWithSnapshot("a");
        Step b = addWithSnapshot("b");
        final Step[] w = new Step[1];
        onEdt(new Callable<Void>() {
            public Void call() {
                recorder.addWaitFor(Action.waitFor(named("t.status"), "text", "idle", 1000L));
                w[0] = recorder.scenario().steps.get(2);
                return null;
            }
        });
        assertTrue(recorder.hasSnapshot(a));
        move(w[0], -1);
        assertEquals(Arrays.asList(a, w[0], b), recorder.scenario().steps);
        assertFalse("a is directly before the WAIT_FOR", recorder.hasSnapshot(a));
        assertFalse("a gets no mark: WAIT_FOR follows", recorder.goldenRemoved(a));
        assertTrue("b needs a golden now", recorder.goldenRemoved(b));
    }

    @Test
    public void moveMarksTheStepBeforeThePairAndNotTheOneBeforeTheWaitFor() throws Exception {
        Step a = addWithSnapshot("a");
        final Step[] w = new Step[1];
        final Step[] b = new Step[1];
        final Step[] c = new Step[1];
        onEdt(new Callable<Void>() {
            public Void call() {
                b[0] = recorder.addForTest(Action.click(textLocator("b")));
                recorder.addWaitFor(Action.waitFor(named("t.status"), "text", "idle", 1000L));
                w[0] = recorder.scenario().steps.get(2);
                c[0] = recorder.addForTest(Action.click(textLocator("c")));
                return null;
            }
        });
        awaitSnapshot(c[0], 10000);
        assertFalse(recorder.hasSnapshot(b[0]));
        move(w[0], +1);
        assertEquals(Arrays.asList(a, b[0], c[0], w[0]), recorder.scenario().steps);
        assertTrue(recorder.goldenRemoved(b[0]));
        assertFalse(recorder.hasSnapshot(c[0]));
        assertFalse(recorder.goldenRemoved(c[0]));
    }

    /** A quiet wait that started before changed() must not take the snapshot: it shows the state after the change. */
    @Test
    public void changedDuringTheQuietWaitTakesTheSnapshotAfterTheChange() throws Exception {
        final Step a = onEdt(new Callable<Step>() {
            public Step call() {
                return recorder.addForTest(Action.click(textLocator("a")));
            }
        });
        Thread.sleep(100);   // inside the first quiet wait (400 ms)
        onEdt(new Callable<Void>() {
            public Void call() {
                recorder.changed(a, a.action.toString());
                // The label changes after the first quiet wait would have ended.
                javax.swing.Timer t = new javax.swing.Timer(600, new java.awt.event.ActionListener() {
                    public void actionPerformed(java.awt.event.ActionEvent e) {
                        status.setText("late");
                    }
                });
                t.setRepeats(false);
                t.start();
                return null;
            }
        });
        awaitSnapshot(a, 10000);
        for (smoker.core.model.NodeSnapshot n : recorder.snapshot(a).nodes) {
            if ("t.status".equals(n.name)) {
                assertEquals("late", n.text);
                return;
            }
        }
        fail("no node t.status");
    }

    @Test
    public void movedStepGetsNoNewSnapshot() throws Exception {
        addWithSnapshot("a");
        Step b = addWithSnapshot("b");
        move(b, -1);
        Thread.sleep(recorder.scenario().quietMs * 3L);
        assertFalse(recorder.hasSnapshot(b));
    }

    @Test
    public void saveWritesNoGoldenForAMovedStep() throws Exception {
        Step a = addWithSnapshot("a");
        Step b = addWithSnapshot("b");
        Step c = addWithSnapshot("c");
        move(b, -1);
        recorder.save();
        Map<String, Snapshot> golden = ScenarioFiles.readGolden(Paths.get(FILE));
        assertTrue(golden.keySet().toString(), golden.containsKey(c.id));
        assertFalse(golden.containsKey(a.id));
        assertFalse(golden.containsKey(b.id));
    }

    @Test
    public void aSavedScenarioWithoutASkipHasNoSkipKey() throws Exception {
        addWithSnapshot("a");
        recorder.save();
        String text = new String(java.nio.file.Files.readAllBytes(Paths.get(FILE)), java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(text, text.contains("\"skip\""));
    }

    @Test
    public void changedMakesTheStepPendingAgain() throws Exception {
        final Step a = addWithSnapshot("a");
        final String before = a.action.toString();
        onEdt(new Callable<Void>() {
            public Void call() {
                a.action.count = 2;
                recorder.changed(a, before);
                assertFalse(recorder.hasSnapshot(a));
                return null;
            }
        });
        assertEquals(a.action.toString(), a.name);
        assertFalse(before.equals(a.name));
        awaitSnapshot(a, 5000);
    }

    @Test
    public void changedKeepsACustomName() throws Exception {
        final Step a = addWithSnapshot("a");
        a.name = "my name";
        final String before = a.action.toString();
        onEdt(new Callable<Void>() {
            public Void call() {
                a.action.count = 2;
                recorder.changed(a, before);
                return null;
            }
        });
        assertEquals("my name", a.name);
    }

    @Test
    public void changedClearsTheGoldenRemovedMark() throws Exception {
        final Step a = addWithSnapshot("a");
        Step b = addWithSnapshot("b");
        move(b, -1);
        assertTrue(recorder.goldenRemoved(a));
        onEdt(new Callable<Void>() {
            public Void call() {
                recorder.changed(a, a.action.toString());
                return null;
            }
        });
        assertFalse(recorder.goldenRemoved(a));
        awaitSnapshot(a, 5000);
    }

    @Test
    public void previousSnapshotSkipsStepsWithoutOne() throws Exception {
        Step a = addWithSnapshot("a");
        Step b = addWithSnapshot("b");
        Step c = addWithSnapshot("c");
        Snapshot snapA = recorder.snapshot(a);
        move(c, -1);   // order a, c, b; the goldens of b and c are gone
        assertSame(snapA, recorder.previousSnapshot(b));
        assertNull(recorder.previousSnapshot(a));
    }

    @Test
    public void setGroupTrims() throws Exception {
        final Step a = addWithSnapshot("a");
        onEdt(new Callable<Void>() {
            public Void call() {
                recorder.setGroup(a, "  Create order ");
                assertEquals("Create order", a.group);
                recorder.setGroup(a, " ");
                assertNull(a.group);
                return null;
            }
        });
    }

    @Test
    public void unsavedIsFalseAtTheStartAndTrueAfterAStep() throws Exception {
        assertFalse(recorder.unsaved());
        addWithSnapshot("a");
        assertTrue(recorder.unsaved());
    }

    @Test
    public void aSaveSetsUnsavedFalseAndARenameSetsItTrue() throws Exception {
        final Step a = addWithSnapshot("a");
        recorder.save();
        assertFalse(recorder.unsaved());
        onEdt(new Callable<Void>() {
            public Void call() {
                recorder.rename(a, "  first  ");
                return null;
            }
        });
        assertEquals("first", a.name);
        assertTrue(recorder.unsaved());
    }

    @Test
    public void aNewSnapshotSetsUnsavedTrue() throws Exception {
        final Scenario sc = new Scenario();
        sc.quietMs = 200;
        final Recorder r = new Recorder(recordConfig(), sc, new HashMap<String, Snapshot>());
        try {
            Step s = onEdt(new Callable<Step>() {
                public Step call() {
                    return r.addForTest(Action.click(textLocator("x")));
                }
            });
            long end = System.currentTimeMillis() + 10000;
            while (!r.hasSnapshot(s) && System.currentTimeMillis() < end) Thread.sleep(20);
            assertTrue(r.hasSnapshot(s));
            r.save();
            assertFalse(r.unsaved());
            final Step t = onEdt(new Callable<Step>() {
                public Step call() {
                    return r.addForTest(Action.click(textLocator("y")));
                }
            });
            r.save();
            assertFalse(r.unsaved());
            end = System.currentTimeMillis() + 10000;
            while (!r.hasSnapshot(t) && System.currentTimeMillis() < end) Thread.sleep(20);
            assertTrue(r.unsaved());
        } finally {
            r.close();
        }
    }

    @Test
    public void goldenMarkGivesEachOfTheFourValues() throws Exception {
        final Step a = addWithSnapshot("a");
        assertEquals("ok", recorder.goldenMark(a));
        final Scenario sc = new Scenario();
        sc.quietMs = 60_000;   // the snapshot thread waits: the last step stays pending
        final Recorder r = new Recorder(recordConfig(), sc, new HashMap<String, Snapshot>());
        try {
            Step p = onEdt(new Callable<Step>() {
                public Step call() {
                    return r.addForTest(Action.click(textLocator("p")));
                }
            });
            assertEquals("pending", r.goldenMark(p));
            Step w = onEdt(new Callable<Step>() {
                public Step call() {
                    r.addWaitFor(Action.waitFor(named("t.status"), "text", "idle", null));
                    return r.scenario().steps.get(1);
                }
            });
            assertEquals("beforeWait", r.goldenMark(p));
            assertEquals("pending", r.goldenMark(w));
        } finally {
            r.close();
        }
        Step none = new Step("s099", "n", Action.click(textLocator("n")));
        recorder.scenario().steps.add(none);
        assertEquals("none", recorder.goldenMark(none));
    }

    @Test
    public void endTextInputGivesTheSetTextOfTheFocusedField() throws Exception {
        final javax.swing.JTextField field = onEdt(new Callable<javax.swing.JTextField>() {
            public javax.swing.JTextField call() {
                javax.swing.JTextField f = new javax.swing.JTextField("a");
                f.setName("t.field");
                frame.getContentPane().add(f, java.awt.BorderLayout.SOUTH);
                frame.pack();
                recorder.start();
                recorder.eventDispatched(new java.awt.event.FocusEvent(f, java.awt.event.FocusEvent.FOCUS_GAINED));
                f.setText("abc");
                recorder.endTextInput();
                return f;
            }
        });
        assertEquals(1, recorder.scenario().steps.size());
        Step s = recorder.scenario().steps.get(0);
        assertEquals(Action.Type.SET_TEXT, s.action.type);
        assertEquals("t.field", s.action.locator.name);
        assertEquals("abc", s.action.value);
        assertEquals("abc", field.getText());
    }

    @Test
    public void renameRefusesAnEmptyName() throws Exception {
        final Step a = addWithSnapshot("a");
        for (final String bad : new String[] {"", "   ", null}) {
            try {
                onEdt(new Callable<Void>() {
                    public Void call() {
                        recorder.rename(a, bad);
                        return null;
                    }
                });
                fail("an empty name is refused");
            } catch (IllegalArgumentException e) {
                assertEquals("the name is empty", e.getMessage());
            }
        }
        assertTrue(!"".equals(a.name));
    }

    // ---- helpers -----------------------------------------------------------------------------

    private Step addWithSnapshot(final String text) throws Exception {
        Step s = onEdt(new Callable<Step>() {
            public Step call() {
                return recorder.addForTest(Action.click(textLocator(text)));
            }
        });
        awaitSnapshot(s, 10000);
        return s;
    }

    private void move(final Step s, final int delta) throws Exception {
        onEdt(new Callable<Void>() {
            public Void call() {
                recorder.move(s, delta);
                return null;
            }
        });
    }

    private static Locator textLocator(String text) {
        Locator l = new Locator();
        l.text = text;
        return l;
    }

    private static Locator named(String name) {
        Locator l = new Locator();
        l.name = name;
        return l;
    }

    private void awaitSnapshot(Step s, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (!recorder.hasSnapshot(s)) {
            if (System.currentTimeMillis() > deadline) fail("no snapshot for " + s.id + " within " + ms + " ms");
            Thread.sleep(50);
        }
    }

    private static <T> T onEdt(Callable<T> c) throws Exception {
        return Quiescence.onEdt(c);
    }
}
