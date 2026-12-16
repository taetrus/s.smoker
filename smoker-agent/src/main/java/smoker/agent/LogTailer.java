package smoker.agent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Framework-agnostic log observation (R-10): tails a file and gives its lines to an {@link EventJoiner}.
 * A file that exists at construction is read from its end; a file that appears later is read from 0 (WP-04).
 * Rotation (the size shrinks, or the first bytes change, F-48) restarts at 0. Works for Logback/Log4j output produced inside OSGi bundles
 * that the agent cannot reach via classloaders.
 * The poll thread and {@link #drain()} read under one lock, so the joiner sees each line once and in order.
 */
final class LogTailer extends Thread {

    private final Path file;
    private final Charset cs;
    private final EventJoiner joiner;
    private final Object lock = new Object();
    private final ByteArrayOutputStream partial = new ByteArrayOutputStream();
    private long pos;
    /** The first bytes of the file, at most {@link #HEAD} of them, as read up to {@link #pos}. */
    private byte[] head = new byte[0];
    static final int HEAD = 64;
    private volatile boolean running = true;

    LogTailer(Path file, Charset cs, EventJoiner joiner) {
        super("smoker-tail-" + file.getFileName());
        this.file = file;
        this.cs = cs;
        this.joiner = joiner;
        long start = 0;
        try {
            if (Files.exists(file)) {
                FileChannel in = open(file);
                try {
                    start = in.size();
                    head = firstBytes(in, (int) Math.min(HEAD, start));
                } finally {
                    in.close();
                }
            }
        } catch (IOException e) {
            // read from 0 when it can be read
        }
        this.pos = start;
        setDaemon(true);
    }

    void stopTailing() {
        running = false;
    }

    /** Reads the file to its end on the calling thread, then closes the open event (WP-04, F-08). */
    void drain() {
        synchronized (lock) {
            try {
                readToEnd();
            } catch (IOException e) {
                // the file is gone or locked: the next poll tries again
            }
            joiner.close();
        }
    }

    @Override
    public void run() {
        while (running) {
            try {
                synchronized (lock) {
                    readToEnd();
                }
                Thread.sleep(150);
            } catch (IOException | RuntimeException e) {
                // the poll thread keeps reading: a later poll tries again
                try { Thread.sleep(500); } catch (InterruptedException ie) { return; }
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /**
     * Opens the log file for one read. On Windows a {@code RandomAccessFile} refuses a rename or a delete of the open
     * file, so a rollover of the application during the read fails; a channel of NIO allows both (F-47).
     */
    static FileChannel open(Path file) throws IOException {
        return FileChannel.open(file, StandardOpenOption.READ);
    }

    /** Caller holds {@link #lock}. */
    private void readToEnd() throws IOException {
        if (!Files.exists(file)) return;
        FileChannel in = open(file);
        try {
            long len = in.size();
            if (len < pos || !sameStart(in)) {   // rotated/truncated, or a new file (F-48)
                pos = 0;
                partial.reset();
                head = new byte[0];
            }
            byte[] buf = new byte[1 << 16];
            while (pos < len) {
                int n = in.read(ByteBuffer.wrap(buf, 0, (int) Math.min(len - pos, buf.length)), pos);
                if (n <= 0) break;
                pos += n;
                long now = System.currentTimeMillis();
                for (int i = 0; i < n; i++) {
                    if (buf[i] != '\n') {
                        partial.write(buf[i]);
                        if (partial.size() >= EventJoiner.MAX_LINE_BYTES) emit(now); // a long line goes in parts
                        continue;
                    }
                    emit(now);
                }
            }
            keepHead(in);
        } finally {
            in.close();
        }
    }

    /**
     * True when the file still starts with {@link #head}. A file that only grows keeps its start; a new file after a
     * rollover has other first bytes (its first line has another time), also when it is already larger than
     * {@link #pos} (F-48).
     */
    private boolean sameStart(FileChannel in) throws IOException {
        return java.util.Arrays.equals(head, firstBytes(in, head.length));
    }

    /** The first {@code n} bytes of the file, or fewer when it is shorter. */
    private static byte[] firstBytes(FileChannel in, int n) throws IOException {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(n);
        while (b.hasRemaining() && in.read(b, b.position()) > 0) { /* read on */ }
        return java.util.Arrays.copyOf(b.array(), b.position());
    }

    /** Keeps the first bytes that were read, at most {@link #HEAD}. Caller holds {@link #lock}. */
    private void keepHead(FileChannel in) throws IOException {
        int n = (int) Math.min(HEAD, pos);
        if (head.length < n) head = firstBytes(in, n);
    }

    private void emit(long now) {
        String line = new String(partial.toByteArray(), cs);
        partial.reset();
        if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
        joiner.lineSafely(line, now, true); // a file holds Logback output
    }
}
