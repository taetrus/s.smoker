package smoker.cli;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The event streams of the web UI without HTTP (WP-11, R-55). */
public class UiStreamsTest {

    private static final String END = "event: end\ndata: {}\n\n";

    private UiStreams streams = new UiStreams(20, 60000);

    @After
    public void closeStreams() {
        streams.close();
    }

    /** A source that the test changes. */
    private static class FakeSource implements UiStreams.Source {
        volatile String state = "{\"n\":1}";
        volatile boolean running = true;
        final AtomicInteger reads = new AtomicInteger();

        @Override
        public String state() throws IOException {
            reads.incrementAndGet();
            return state;
        }

        @Override
        public boolean running() {
            return running;
        }
    }

    private static final class Sink extends ByteArrayOutputStream {
        volatile boolean closed;

        @Override
        public void close() {
            closed = true;
        }

        String text() {
            return new String(toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private interface Condition {
        boolean holds();
    }

    private static void await(String what, Condition c) throws Exception {
        long end = System.nanoTime() + 10000000000L;
        while (!c.holds()) {
            if (System.nanoTime() - end > 0) throw new AssertionError("not in 10 s: " + what);
            Thread.sleep(5);
        }
    }

    private static void awaitText(final Sink sink, final String text) throws Exception {
        try {
            await(text, new Condition() {
                public boolean holds() {
                    return sink.text().equals(text);
                }
            });
        } catch (AssertionError e) {
            assertEquals(text, sink.text());
        }
    }

    private static void awaitReads(final FakeSource s, final int more) throws Exception {
        final int from = s.reads.get();
        await("reads", new Condition() {
            public boolean holds() {
                return s.reads.get() >= from + more;
            }
        });
    }

    private void awaitOpen(final int n) throws Exception {
        await("open() is " + n, new Condition() {
            public boolean holds() {
                return streams.open() == n;
            }
        });
    }

    private static String state(String json) {
        return "event: state\ndata: " + json + "\n\n";
    }

    private static Thread streamThread() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().equals("smoker-ui-streams") && t.isAlive()) return t;
        }
        return null;
    }

    @Test
    public void theFirstStateComesAtOnce() throws Exception {
        streams = new UiStreams(60000, 60000);
        Sink first = new Sink();
        assertTrue(streams.add(first, new FakeSource()));
        awaitText(first, state("{\"n\":1}"));
        // The thread waits for its tick of 60 s now: a new stream does not wait for it.
        Sink second = new Sink();
        assertTrue(streams.add(second, new FakeSource()));
        awaitText(second, state("{\"n\":1}"));
        assertEquals(2, streams.open());
    }

    @Test
    public void thePrettyTextOfAStateBecomesOneLineAndKeepsItsStrings() throws Exception {
        FakeSource s = new FakeSource();
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("a", "x\n  y\r\n\"  z   ä");
        com.google.gson.JsonObject inner = new com.google.gson.JsonObject();
        inner.addProperty("b", "   ");
        o.add("c", inner);
        s.state = smoker.core.io.Json.toString(o);
        assertTrue(s.state, s.state.contains("\n"));
        final Sink sink = new Sink();
        streams.add(sink, s);
        await("the state", new Condition() {
            public boolean holds() {
                return sink.text().endsWith("\n\n");
            }
        });
        String text = sink.text();
        assertTrue(text, text.startsWith("event: state\ndata: "));
        String data = text.substring("event: state\ndata: ".length(), text.length() - 2);
        assertFalse(data, data.contains("\n") || data.contains("\r"));
        assertEquals(o, smoker.core.io.Json.parse(data));
    }

    @Test
    public void aChangedStateIsSentAndAnEqualStateIsNot() throws Exception {
        FakeSource s = new FakeSource();
        Sink sink = new Sink();
        streams.add(sink, s);
        awaitText(sink, state("{\"n\":1}"));
        awaitReads(s, 3);
        assertEquals(state("{\"n\":1}"), sink.text());
        s.state = "{\"n\":2}";
        awaitText(sink, state("{\"n\":1}") + state("{\"n\":2}"));
        awaitReads(s, 3);
        assertEquals(state("{\"n\":1}") + state("{\"n\":2}"), sink.text());
    }

    @Test
    public void endComesAfterTheLastStateAndClosesTheStream() throws Exception {
        FakeSource s = new FakeSource();
        Sink sink = new Sink();
        streams.add(sink, s);
        awaitText(sink, state("{\"n\":1}"));
        s.state = "{\"n\":2}";
        s.running = false;
        awaitOpen(0);
        assertEquals(state("{\"n\":1}") + state("{\"n\":2}") + END, sink.text());
        assertTrue(sink.closed);
    }

    /** The run ends between the two questions of one tick: the last state must be the final one. */
    @Test
    public void aRunThatEndsBetweenTheTwoQuestionsGivesItsFinalStateBeforeEnd() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        // The run ends after the first question, whichever it is. The first question sees the run in progress.
        UiStreams.Source s = new UiStreams.Source() {
            public String state() {
                return calls.getAndIncrement() == 0 ? "{\"last\":false}" : "{\"last\":true}";
            }

            public boolean running() {
                return calls.getAndIncrement() == 0;
            }
        };
        Sink sink = new Sink();
        streams.add(sink, s);
        awaitOpen(0);
        assertEquals(state("{\"last\":true}") + END, sink.text());
    }

    @Test
    public void aFinishedRunGivesStateAndEndAtOnce() throws Exception {
        streams = new UiStreams(60000, 60000);
        FakeSource s = new FakeSource();
        s.running = false;
        Sink sink = new Sink();
        assertTrue(streams.add(sink, s));
        awaitOpen(0);
        assertEquals(state("{\"n\":1}") + END, sink.text());
        assertTrue(sink.closed);
        assertEquals(1, s.reads.get());
    }

    @Test
    public void aWriteErrorRemovesTheStream() throws Exception {
        final CountDownLatch closed = new CountDownLatch(1);
        OutputStream bad = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("the client went away");
            }

            @Override
            public void close() throws IOException {
                closed.countDown();
                throw new IOException("the client went away");
            }
        };
        FakeSource s = new FakeSource();
        Sink good = new Sink();
        streams.add(bad, new FakeSource());
        streams.add(good, s);
        awaitOpen(1);
        assertTrue(closed.await(10, TimeUnit.SECONDS));
        awaitText(good, state("{\"n\":1}"));
        s.state = "{\"n\":2}";
        awaitText(good, state("{\"n\":1}") + state("{\"n\":2}"));
    }

    @Test
    public void aSourceThatThrowsDoesNotStopTheOtherStreams() throws Exception {
        final Throwable[] errors = {new IOException("io"), new SessionData.NotFound("no run"),
                new IllegalStateException("defect"), new AssertionError("error")};
        Sink[] sinks = new Sink[errors.length];
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream old = System.err;
        System.setErr(new PrintStream(err, true));
        try {
            for (int i = 0; i < errors.length; i++) {
                final Throwable e = errors[i];
                sinks[i] = new Sink();
                streams.add(sinks[i], new FakeSource() {
                    @Override
                    public String state() throws IOException {
                        if (e instanceof IOException) throw (IOException) e;
                        if (e instanceof Error) throw (Error) e;
                        throw (RuntimeException) e;
                    }
                });
            }
            FakeSource s = new FakeSource();
            Sink good = new Sink();
            streams.add(good, s);
            awaitOpen(1);
            awaitText(good, state("{\"n\":1}"));
            s.state = "{\"n\":2}";
            awaitText(good, state("{\"n\":1}") + state("{\"n\":2}"));
        } finally {
            System.setErr(old);
        }
        for (Sink sink : sinks) {
            assertEquals("no end event: the state is not known", "", sink.text());
            assertTrue(sink.closed);
        }
        // A missing run is normal. A defect of the tool gives one line each.
        String text = err.toString();
        assertFalse(text, text.contains("no run") || text.contains("\tat "));
        assertTrue(text, text.contains("ui: an event stream ended: java.lang.IllegalStateException: defect"));
        assertTrue(text, text.contains("ui: an event stream ended: java.lang.AssertionError: error"));
        assertEquals(text, 2, text.trim().split("\r?\n").length);
    }

    @Test
    public void theSeventeenthStreamIsRefused() throws Exception {
        FakeSource[] s = new FakeSource[16];
        for (int i = 0; i < 16; i++) {
            s[i] = new FakeSource();
            assertTrue(String.valueOf(i), streams.add(new Sink(), s[i]));
        }
        assertEquals(16, streams.open());
        Sink refused = new Sink();
        assertFalse(streams.add(refused, new FakeSource()));
        assertEquals(16, streams.open());
        assertEquals("", refused.text());
        s[3].running = false;
        awaitOpen(15);
        assertTrue("a place is free again", streams.add(new Sink(), new FakeSource()));
    }

    @Test
    public void aKeepLineComesWithoutAnEvent() throws Exception {
        streams = new UiStreams(20, 60);
        FakeSource s = new FakeSource();
        Sink sink = new Sink();
        long start = System.nanoTime();
        streams.add(sink, s);
        awaitText(sink, state("{\"n\":1}") + ": keep\n\n");
        assertTrue("not before 60 ms", System.nanoTime() - start >= 60000000L);
        awaitText(sink, state("{\"n\":1}") + ": keep\n\n: keep\n\n");
    }

    @Test
    public void theThreadWaitsWithoutStreamsAndServesALaterStream() throws Exception {
        assertEquals("no thread before the first stream", null, streamThread());
        FakeSource s = new FakeSource();
        s.running = false;
        streams.add(new Sink(), s);
        awaitOpen(0);
        final Thread t = streamThread();
        assertTrue(t != null && t.isDaemon());
        await("the thread waits without a time limit", new Condition() {
            public boolean holds() {
                return t.getState() == Thread.State.WAITING;
            }
        });
        Sink later = new Sink();
        streams.add(later, new FakeSource());
        awaitText(later, state("{\"n\":1}"));
    }

    /** A client that does not read blocks a write. The interrupt after the limit ends that stream only. */
    @Test
    public void aBlockedWriteEndsAfterTheLimitAndTheOtherStreamsGoOn() throws Exception {
        streams = new UiStreams(20, 60000, 200);
        final CountDownLatch closed = new CountDownLatch(1);
        OutputStream blocked = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt(); // as a socket channel does
                    throw new java.nio.channels.ClosedByInterruptException();
                }
            }

            @Override
            public void close() {
                if (Thread.currentThread().isInterrupted()) return;
                closed.countDown();
            }
        };
        final AtomicInteger interrupted = new AtomicInteger();
        FakeSource s = new FakeSource() {
            @Override
            public String state() throws IOException {
                if (Thread.currentThread().isInterrupted()) interrupted.incrementAndGet();
                return super.state();
            }
        };
        streams.add(blocked, new FakeSource());
        Sink good = new Sink();
        streams.add(good, s);
        awaitText(good, state("{\"n\":1}"));
        awaitOpen(1);
        assertTrue("the close sees no interrupt", closed.await(10, TimeUnit.SECONDS));
        awaitReads(s, 20);
        assertEquals("the interrupt stays in the write", 0, interrupted.get());
        s.state = "{\"n\":2}";
        awaitText(good, state("{\"n\":1}") + state("{\"n\":2}"));
    }

    @Test
    public void closeClosesAllStreamsAndEndsTheThread() throws Exception {
        Sink a = new Sink();
        Sink b = new Sink();
        streams.add(a, new FakeSource());
        streams.add(b, new FakeSource());
        awaitText(a, state("{\"n\":1}"));
        Thread t = streamThread();
        assertTrue(t != null);
        streams.close();
        assertEquals(0, streams.open());
        assertTrue(a.closed && b.closed);
        t.join(10000);
        assertFalse(t.isAlive());
        streams.close();
        assertFalse("no stream after the close", streams.add(new Sink(), new FakeSource()));
    }

    @Test
    public void closeDoesNotWaitForABlockedWrite() throws Exception {
        final CountDownLatch inWrite = new CountDownLatch(1);
        OutputStream blocked = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                inWrite.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException e) {
                    throw new java.nio.channels.ClosedByInterruptException();
                }
            }
        };
        streams = new UiStreams(20, 60000, 60000);
        streams.add(blocked, new FakeSource());
        assertTrue(inWrite.await(10, TimeUnit.SECONDS));
        Thread t = streamThread();
        streams.close();
        t.join(10000);
        assertFalse(t.isAlive());
        assertEquals(0, streams.open());
    }

    @Test
    public void anErrorOnTheCloseOfOneStreamDoesNotEndTheThread() throws Exception {
        java.io.OutputStream bad = new java.io.OutputStream() {
            @Override
            public void write(int b) {
                // discard
            }

            @Override
            public void close() {
                throw new AssertionError("close failed");
            }
        };
        FakeSource over = new FakeSource();
        over.running = false;
        assertTrue(streams.add(bad, over));
        awaitOpen(0);
        Sink next = new Sink();
        assertTrue(streams.add(next, new FakeSource()));
        awaitText(next, state("{\"n\":1}"));
    }

    @Test
    public void aStreamIsRefusedAfterTheThreadEnded() throws Exception {
        streams.roundHook = new Runnable() {
            @Override
            public void run() {
                throw new AssertionError("the thread dies");
            }
        };
        assertTrue(streams.add(new Sink(), new FakeSource()));
        await("the thread ended", new Condition() {
            public boolean holds() {
                return streamThread() == null;
            }
        });
        Sink late = new Sink();
        assertFalse(streams.add(late, new FakeSource()));
        assertFalse(late.closed);
        assertEquals("", late.text());
    }

    /** A source of a recording: read each 100 ms (WP-13, spec section 8.3). */
    private static class FastSource extends FakeSource {
        @Override
        public long periodMs() {
            return 100;
        }
    }

    /** A source of a run: read each 500 ms. */
    private static class SlowSource extends FakeSource {
        @Override
        public long periodMs() {
            return 500;
        }
    }

    @Test
    public void aSourceWithPeriod100IsServedMoreOftenThanOneWith500() throws Exception {
        FakeSource slow = new SlowSource();
        FastSource fast = new FastSource();
        streams.add(new Sink(), slow);
        streams.add(new Sink(), fast);
        awaitReads(fast, 1);
        awaitReads(slow, 1);
        Thread.sleep(1200);
        int f = fast.reads.get();
        int sl = slow.reads.get();
        assertTrue("fast " + f + ", slow " + sl, f >= 2 * sl);
        assertTrue("slow " + sl + ": at most one read each 500 ms", sl <= 4);
        assertTrue("fast " + f + ": about one read each 100 ms", f >= 6);
    }

    @Test
    public void theLimitOf16CountsBothKinds() throws Exception {
        for (int i = 0; i < 16; i++) {
            assertTrue(String.valueOf(i), streams.add(new Sink(), i % 2 == 0 ? new SlowSource() : new FastSource()));
        }
        assertEquals(16, streams.open());
        assertFalse(streams.add(new Sink(), new FastSource()));
        assertFalse(streams.add(new Sink(), new SlowSource()));
        assertEquals(16, streams.open());
    }

    @Test
    public void aSourceWithoutAPeriodIsServedEachRound() throws Exception {
        FakeSource s = new FakeSource();
        assertEquals(0, s.periodMs());
        streams.add(new Sink(), s);
        awaitReads(s, 1);
        Thread.sleep(500);
        assertTrue("reads " + s.reads.get(), s.reads.get() >= 10);
    }
}
