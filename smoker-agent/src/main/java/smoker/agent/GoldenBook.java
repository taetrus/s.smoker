package smoker.agent;

import smoker.core.model.Action;
import smoker.core.model.Scenario;
import smoker.core.model.Snapshot;
import smoker.core.model.Step;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * The golden snapshots of a recording and the steps that wait for one (R-23, F-21). It owns the snapshot thread and
 * the locks of its state: {@code snapshots} guards the snapshots and the marks "golden removed", {@code pendingSnapshots}
 * guards the pending steps and the change counters. The {@link Recorder} calls it; it tells the recorder through
 * {@link Owner}.
 */
final class GoldenBook {

    /** What the book tells the recorder. */
    interface Owner {
        /** A golden is stored now: the scenario changed since the last save. Any thread. */
        void goldenChanging();

        /** The goldens of {@code steps} are stored. Any thread. */
        void goldenStored(List<Step> steps);

        /** A status text for the log and the toolbar. Any thread. */
        void say(String text);
    }

    private final Scenario scenario;
    private final SnapshotTaker taker;
    private final Owner owner;
    /** Golden snapshot per step id. The snapshot thread writes it, the EDT reads it: guard it with its own lock. */
    private final LinkedHashMap<String, Snapshot> snapshots = new LinkedHashMap<String, Snapshot>();
    /** Steps without a snapshot yet. Only the EDT removes a step from it (F-21), together with its snapshot. */
    private final List<Step> pendingSnapshots = new LinkedList<Step>();
    /** Change counter per step id, guarded by {@code pendingSnapshots}: {@link #changed} counts up (spec 6, Events). */
    private final Map<String, Integer> changeCount = new LinkedHashMap<String, Integer>();
    /** Ids of the steps whose golden a move removed. Guarded by {@code snapshots}. */
    private final Set<String> goldenRemoved = new HashSet<String>();
    /** Set by {@link #markClosed}: the snapshot thread ends. */
    private volatile boolean closed;
    private final Thread snapshotThread;

    /** @param golden the existing golden snapshots of {@code scenario}; empty for a new scenario */
    GoldenBook(Scenario scenario, SnapshotTaker taker, Map<String, Snapshot> golden, Owner owner) {
        this.scenario = scenario;
        this.taker = taker;
        this.owner = owner;
        this.snapshots.putAll(golden);
        snapshotThread = new Thread(new Runnable() {
            @Override
            public void run() {
                snapshotLoop();
            }
        }, "smoker-recorder-snapshots");
        snapshotThread.setDaemon(true);
        snapshotThread.start();
    }

    /**
     * The first step of {@link Recorder#close}: a pending step gets no snapshot after this call. {@link #stopThread}
     * is the last step; the two calls keep the order of the close before the split (PR 5).
     */
    void markClosed() {
        closed = true;
    }

    /** The last step of {@link Recorder#close}: wakes the snapshot thread, which then ends. */
    void stopThread() {
        snapshotThread.interrupt();
    }

    boolean hasSnapshot(Step s) {
        synchronized (snapshots) {
            return snapshots.containsKey(s.id);
        }
    }

    /** The golden snapshot of {@code s}, or null while it is pending. */
    Snapshot snapshot(Step s) {
        synchronized (snapshots) {
            return snapshots.get(s.id);
        }
    }

    /** The goldens of {@code steps} that exist, in the order of {@code steps}: the content of the golden file. */
    LinkedHashMap<String, Snapshot> inOrder(List<Step> steps) {
        LinkedHashMap<String, Snapshot> golden = new LinkedHashMap<String, Snapshot>();
        synchronized (snapshots) {
            for (Step s : steps) {
                Snapshot snap = snapshots.get(s.id);
                if (snap != null) golden.put(s.id, snap);
            }
        }
        return golden;
    }

    /** True after a move removed the golden of {@code s}, until {@link #changed} clears the mark (spec 7.3). */
    boolean goldenRemoved(Step s) {
        synchronized (snapshots) {
            return goldenRemoved.contains(s.id);
        }
    }

    /** Sets the mark "golden removed" of {@code s}. */
    void markRemoved(Step s) {
        synchronized (snapshots) {
            goldenRemoved.add(s.id);
        }
    }

    /**
     * The golden part of {@link Recorder#changed}: the golden of {@code s} goes and the step is pending again, unless
     * a WAIT_FOR step follows (the player takes no snapshot there). A quiet wait that started before this call does not
     * take the snapshot. Must run on the EDT.
     */
    void changed(Step s, boolean beforeWait) {
        synchronized (snapshots) {
            snapshots.remove(s.id);
            goldenRemoved.remove(s.id);
        }
        synchronized (pendingSnapshots) {
            Integer n = changeCount.get(s.id);
            changeCount.put(s.id, n == null ? 1 : n + 1);
            if (!beforeWait && !pendingSnapshots.contains(s)) pendingSnapshots.add(s);
            pendingSnapshots.notifyAll();
        }
    }

    boolean isPending(Step s) {
        synchronized (pendingSnapshots) {
            return pendingSnapshots.contains(s);
        }
    }

    /** Removes the golden and the pending state of {@code s}; the mark "golden removed" is set or cleared. */
    void dropGolden(Step s, boolean mark) {
        synchronized (pendingSnapshots) {
            pendingSnapshots.remove(s);
        }
        synchronized (snapshots) {
            snapshots.remove(s.id);
            if (mark) goldenRemoved.add(s.id);
            else goldenRemoved.remove(s.id);
        }
    }

    /** The golden part of {@link Recorder#remove}: the golden, the mark, the change counter and the pending state go. */
    void remove(Step s) {
        synchronized (snapshots) {
            snapshots.remove(s.id);
            goldenRemoved.remove(s.id);
        }
        synchronized (pendingSnapshots) {
            changeCount.remove(s.id);
            pendingSnapshots.remove(s);   // else the snapshot thread stores a golden for a step that is gone (F-44)
        }
    }

    /** A new step waits for its snapshot: the snapshot thread takes it when the UI is quiet. */
    void addPending(Step s) {
        synchronized (pendingSnapshots) {
            pendingSnapshots.add(s);
            pendingSnapshots.notifyAll();
        }
    }

    /**
     * A WAIT_FOR step comes after {@code last}: the player takes no snapshot there (spec 6.4), so its snapshot goes,
     * taken or pending. The mark "golden removed" does not change. Must run on the EDT.
     */
    void dropBeforeWaitFor(Step last) {
        synchronized (pendingSnapshots) {
            pendingSnapshots.remove(last);
        }
        synchronized (snapshots) {
            snapshots.remove(last.id);
        }
    }

    /**
     * On the EDT, at the first input of the next step: takes the snapshot of every pending step now, before the input
     * changes the UI (F-21). Normally only the newest step is pending. An older pending step had no input after it
     * either, so the current state is its state too: one snapshot serves all of them.
     * <p>A WAIT_FOR step whose condition does not hold yet (WP-03):
     * <ul>
     * <li>FOCUS_GAINED: the step stays pending. A window that shows, or a modal dialog that closes, gives this event
     * without input in the application. The snapshot thread takes the step after the match, as the player does.</li>
     * <li>MOUSE_PRESSED, KEY_PRESSED: F-21 wins. The step gets the snapshot now, and the recorder gives a warning.</li>
     * </ul>
     *
     * @param focusGained true for FOCUS_GAINED, false for a mouse press or a key press
     */
    void takePendingSnapshots(boolean focusGained) {
        List<Step> due = new ArrayList<Step>();
        List<Step> early = new ArrayList<Step>();
        synchronized (pendingSnapshots) {
            for (Iterator<Step> it = pendingSnapshots.iterator(); it.hasNext(); ) {
                Step s = it.next();
                if (isWaiting(s)) {
                    if (focusGained) continue;
                    early.add(s);
                }
                due.add(s);
                it.remove();
            }
        }
        for (Step s : early) {
            owner.say("WAIT_FOR " + s.action.locator + " did not match before the next input: its golden shows the state"
                    + " before the match");
        }
        if (due.isEmpty()) return;
        try {
            store(due, taker.take());
        } catch (RuntimeException e) {
            owner.say("snapshot failed: " + e);
        }
    }

    /** True for a WAIT_FOR step whose condition does not match now. Must run on the EDT. */
    private static boolean isWaiting(Step s) {
        if (s.action == null || s.action.type != Action.Type.WAIT_FOR) return false;
        try {
            Pattern p = WaitCondition.validate(s.action);
            return !WaitCondition.matches(p, WaitCondition.read(s.action.locator, s.action.attribute));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private void store(List<Step> steps, Snapshot snap) {
        owner.goldenChanging();
        synchronized (snapshots) {
            for (Step s : steps) {
                if (!snapshots.containsKey(s.id)) snapshots.put(s.id, snap);
            }
        }
        owner.goldenStored(steps);
    }

    /**
     * Off-EDT loop for the last step and for steps that become quiet in time: wait for the UI to settle, then store
     * the golden snapshot. The step stays pending while the loop waits. The snapshot runs on the EDT and takes the
     * step only if it is still pending: if an input came first, the EDT has already taken its snapshot.
     */
    private void snapshotLoop() {
        while (true) {
            final Step s;
            final int changesBefore;
            synchronized (pendingSnapshots) {
                while (pendingSnapshots.isEmpty()) {
                    if (closed) return;
                    try { pendingSnapshots.wait(); } catch (InterruptedException e) { return; }
                }
                if (closed) return;
                s = pendingSnapshots.get(0);
                changesBefore = changeCountOf(s);
            }
            try {
                if (s.action != null && s.action.type == Action.Type.WAIT_FOR) awaitCondition(s);
                Quiescence.await(scenario.quietMs, scenario.stepTimeoutMs);
                if (closed) return;
                Quiescence.onEdt(new Callable<Void>() {
                    @Override
                    public Void call() {
                        synchronized (pendingSnapshots) {
                            if (!pendingSnapshots.contains(s)) return null;
                            // changed() came during the quiet wait: wait again (the step stays pending)
                            if (changeCountOf(s) != changesBefore) return null;
                            pendingSnapshots.remove(s);
                        }
                        store(Collections.singletonList(s), taker.take());
                        return null;
                    }
                });
            } catch (Exception e) {
                owner.say("snapshot failed: " + e);
            }
        }
    }

    /** Must hold the lock of {@code pendingSnapshots}. */
    private int changeCountOf(Step s) {
        Integer n = changeCount.get(s.id);
        return n == null ? 0 : n;
    }

    private static final BooleanSupplier NO_HANG = new BooleanSupplier() {
        @Override
        public boolean getAsBoolean() {
            return false;
        }
    };

    /**
     * Waits until the condition of a WAIT_FOR step matches, so that its snapshot shows the awaited state. On a time-out
     * the step keeps its place and gets the snapshot of the current state. Runs on the snapshot thread.
     */
    private void awaitCondition(final Step s) {
        Pattern p;
        try {
            p = WaitCondition.validate(s.action);
        } catch (IllegalArgumentException e) {
            owner.say("WAIT_FOR is not valid: " + e.getMessage());
            return;
        }
        WaitCondition.Outcome o = WaitCondition.await(s.action, p, NO_HANG, new BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return closed || !isPending(s);   // the step has its snapshot or is gone: do not hold the next steps (F-43)
            }
        });
        boolean pending;
        synchronized (pendingSnapshots) {
            pending = pendingSnapshots.contains(s);
        }
        if (o.kind != WaitCondition.Kind.MATCHED && pending) {
            owner.say("WAIT_FOR did not match: " + WaitCondition.timeoutMessage(s.action, o.lastValue));
        }
    }
}
