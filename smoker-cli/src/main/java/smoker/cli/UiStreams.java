package smoker.cli;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * The open event streams of the server (WP-11, R-55). One daemon thread reads the state of each stream and writes to
 * each stream whose state changed. Without a stream, the thread waits. Each stream reads its own state. The thread
 * makes a round each tick and serves each stream whose period ({@link Source#periodMs}) passed (WP-13).
 *
 * <p>A write to a client that does not read blocks when the buffers are full. A second daemon thread, the guard,
 * interrupts a write that takes longer than the write limit. The interrupt closes the channel of that client only,
 * and the stream ends. The guard interrupts only inside a write or a close of a stream, never a read of a file.
 */
final class UiStreams {

    static final int MAX_OPEN = 16;
    private static final long WRITE_LIMIT_MS = 5000;
    /** How long {@link #close} waits for the thread. */
    private static final long CLOSE_WAIT_MS = 2000;

    /** The run of one stream. The thread asks {@code running()} first, so the last state before {@code end} is the final one. */
    interface Source {
        /** The state as JSON. An exception ends the stream without {@code end}. */
        String state() throws IOException;

        boolean running();

        /**
         * How often the thread reads this source, in ms; 0 is each round (the tick). The server gives a run 500 and a
         * recording 100 (WP-13, spec section 8.3).
         */
        default long periodMs() {
            return 0;
        }
    }

    private static final class Stream {
        final OutputStream out;
        final Source source;
        final long period;
        String last;
        long lastWrite = System.nanoTime();
        /** The stream gets its next turn from this time on. A new stream has its turn at once. */
        long due = lastWrite;

        Stream(OutputStream out, Source source) {
            this.out = out;
            this.source = source;
            this.period = TimeUnit.MILLISECONDS.toNanos(source.periodMs());
        }
    }

    private final long tick;
    private final long keep;
    private final long writeLimit;

    /** Guards all fields below. */
    private final Object lock = new Object();
    private final List<Stream> streams = new ArrayList<Stream>();
    private Thread thread;
    /** A stream came that had no turn yet. */
    private boolean fresh;
    private boolean closed;
    /** The thread ended. */
    private boolean done;
    private boolean writing;
    private long writeStart;

    /** Test hook: runs at the start of each round of the thread, outside the guard of one stream. Null in production. */
    volatile Runnable roundHook;

    UiStreams(long tickMs, long keepMs) {
        this(tickMs, keepMs, WRITE_LIMIT_MS);
    }

    UiStreams(long tickMs, long keepMs, long writeLimitMs) {
        this.tick = TimeUnit.MILLISECONDS.toNanos(tickMs);
        this.keep = TimeUnit.MILLISECONDS.toNanos(keepMs);
        this.writeLimit = TimeUnit.MILLISECONDS.toNanos(writeLimitMs);
    }

    /** @return false when {@value #MAX_OPEN} streams are open or the streams are closed or the thread ended; then {@code out} is not touched */
    boolean add(OutputStream out, Source source) {
        synchronized (lock) {
            if (closed || done || streams.size() >= MAX_OPEN) return false;
            if (thread == null) start();
            streams.add(new Stream(out, source));
            fresh = true;
            lock.notifyAll();
            return true;
        }
    }

    int open() {
        synchronized (lock) {
            return streams.size();
        }
    }

    /** Closes all streams and ends the threads. It waits for at most 2 s. */
    void close() {
        Thread t;
        synchronized (lock) {
            closed = true;
            t = thread;
            if (writing) t.interrupt();
            lock.notifyAll();
        }
        if (t == null) return;
        try {
            t.join(CLOSE_WAIT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void start() {
        Thread t = daemon("smoker-ui-streams", new Runnable() {
            @Override
            public void run() {
                try {
                    serveUntilClosed();
                } finally {
                    synchronized (lock) {
                        done = true;
                        lock.notifyAll();
                    }
                }
            }
        });
        Thread guard = daemon("smoker-ui-streams-guard", new Runnable() {
            @Override
            public void run() {
                guard();
            }
        });
        t.start();
        guard.start();
        // Both threads run: only now the fields change (a failed start leaves them null, and the next add tries again).
        thread = t;
    }

    private static Thread daemon(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    // ---- the thread of the streams -------------------------------------------------------------

    private void serveUntilClosed() {
        long next = System.nanoTime();
        while (true) {
            List<Stream> now;
            synchronized (lock) {
                while (!closed && !fresh && (streams.isEmpty() || next - System.nanoTime() > 0)) {
                    try {
                        if (streams.isEmpty()) {
                            lock.wait();
                        } else {
                            waitNanos(next - System.nanoTime());
                        }
                    } catch (InterruptedException e) {
                        // Only the guard and close() interrupt this thread, inside a write. Go on.
                    }
                }
                if (closed) break;
                fresh = false;
                now = new ArrayList<Stream>(streams);
            }
            Runnable hook = roundHook;
            if (hook != null) hook.run();
            long round = System.nanoTime();
            for (Stream s : now) {
                if (isClosed()) break;
                if (s.due - round > 0) continue;
                s.due = round + s.period;
                try {
                    if (!serve(s)) remove(s);
                } catch (Throwable e) {
                    // One stream must not end the others. A run that is gone and a client that went away are normal.
                    if (!(e instanceof IOException) && !(e instanceof SessionData.NotFound)) {
                        System.err.println("ui: an event stream ended: " + e);
                    }
                    remove(s);
                }
            }
            next = System.nanoTime() + tick;
        }
        // No stream can come after the close.
        List<Stream> rest;
        synchronized (lock) {
            rest = new ArrayList<Stream>(streams);
        }
        for (Stream s : rest) remove(s);
    }

    /** @return false when the run is not in progress: the stream got its last state and {@code end} */
    private boolean serve(Stream s) throws IOException {
        boolean running = s.source.running();
        String state = oneLine(s.source.state());
        if (!state.equals(s.last)) {
            write(s, "event: state\ndata: " + state + "\n\n");
            s.last = state;
        }
        if (!running) {
            write(s, "event: end\ndata: {}\n\n");
            return false;
        }
        if (System.nanoTime() - s.lastWrite >= keep) write(s, ": keep\n\n");
        return true;
    }

    /** The JSON on one line. JSON text has no raw line break inside a string, so no string changes. */
    private static String oneLine(String json) {
        return json.replaceAll("[\r\n]+ *", "");
    }

    private void write(Stream s, String text) throws IOException {
        beginWrite();
        try {
            s.out.write(text.getBytes(StandardCharsets.UTF_8));
            s.out.flush();
        } finally {
            endWrite();
        }
        s.lastWrite = System.nanoTime();
    }

    private void remove(Stream s) {
        closeQuietly(s);
        synchronized (lock) {
            streams.remove(s);
        }
    }

    private void closeQuietly(Stream s) {
        beginWrite();
        try {
            s.out.close();
        } catch (Throwable e) {
            // The client went away, or the close failed: the thread must go on for the other streams.
        } finally {
            endWrite();
        }
    }

    private boolean isClosed() {
        synchronized (lock) {
            return closed;
        }
    }

    // ---- the write limit -----------------------------------------------------------------------

    private void beginWrite() {
        synchronized (lock) {
            writing = true;
            writeStart = System.nanoTime();
            lock.notifyAll();
        }
    }

    /** After this, the interrupt of the guard is gone. */
    private void endWrite() {
        synchronized (lock) {
            writing = false;
            Thread.interrupted();
        }
    }

    private void guard() {
        synchronized (lock) {
            while (!done) {
                try {
                    if (!writing) {
                        lock.wait();
                        continue;
                    }
                    long left = writeStart + writeLimit - System.nanoTime();
                    if (left <= 0) {
                        thread.interrupt();
                        left = writeLimit;
                    }
                    waitNanos(left);
                } catch (InterruptedException e) {
                    // Nobody interrupts the guard.
                }
            }
        }
    }

    /** Waits on the lock for at least 1 ms. */
    private void waitNanos(long nanos) throws InterruptedException {
        lock.wait(Math.max(1, TimeUnit.NANOSECONDS.toMillis(nanos) + 1));
    }
}
