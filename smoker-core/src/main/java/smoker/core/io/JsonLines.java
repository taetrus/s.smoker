package smoker.core.io;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Line files of the control channel of a recording (commands.jsonl, events.jsonl).
 * Each file has one writer. A reader opens the file only for the time of one read.
 */
public final class JsonLines {

    public static final int MAX_LINE = 64 * 1024;

    private JsonLines() {
    }

    /** Appends one line (the text and "\n", UTF-8). Opens, writes, forces and closes the file. Creates it when absent. */
    public static void append(Path file, String oneLine) throws IOException {
        if (oneLine.indexOf('\n') >= 0 || oneLine.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("a line has no line end");
        }
        byte[] bytes = (oneLine + "\n").getBytes(StandardCharsets.UTF_8);
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
            ByteBuffer buf = ByteBuffer.wrap(bytes);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
            ch.force(false);
        }
    }

    public static final class Reader {
        private final Path file;
        private final int maxLine;
        private long offset;
        private int skipped;

        public Reader(Path file) {
            this(file, 0);
        }

        /** A reader that starts at the byte {@code offset}: it gives only the lines that follow it. */
        public Reader(Path file, long offset) {
            this(file, offset, MAX_LINE);
        }

        /** A reader that starts at the byte {@code offset} and skips each line longer than {@code maxLine} bytes. */
        public Reader(Path file, long offset, int maxLine) {
            this.file = file;
            this.offset = offset;
            this.maxLine = maxLine;
        }

        /** The complete lines since the last call. A missing file gives an empty list. A file shorter than the offset
         *  is read again from byte 0. A line longer than the limit (MAX_LINE by default) is skipped and counted in skipped(). Empty lines are dropped. */
        public List<String> readNew() throws IOException {
            List<String> lines = new ArrayList<String>();
            byte[] data;
            try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
                long size = ch.size();
                if (size < offset) {
                    offset = 0;
                }
                long n = size - offset;
                if (n <= 0) {
                    return lines;
                }
                if (n > Integer.MAX_VALUE - 8) {
                    n = Integer.MAX_VALUE - 8;
                }
                ByteBuffer buf = ByteBuffer.allocate((int) n);
                long pos = offset;
                while (buf.hasRemaining()) {
                    int r = ch.read(buf, pos);
                    if (r < 0) {
                        break;
                    }
                    pos += r;
                }
                data = new byte[buf.position()];
                System.arraycopy(buf.array(), 0, data, 0, data.length);
            } catch (NoSuchFileException e) {
                offset = 0;
                return lines;
            }
            int start = 0;
            for (int i = 0; i < data.length; i++) {
                if (data[i] != '\n') {
                    continue;
                }
                int end = i;
                if (end > start && data[end - 1] == '\r') {
                    end--;
                }
                int len = end - start;
                if (len > maxLine) {
                    skipped++;
                } else if (len > 0) {
                    lines.add(new String(data, start, len, StandardCharsets.UTF_8));
                }
                start = i + 1;
            }
            offset += start;
            return lines;
        }

        public long offset() {
            return offset;
        }

        public int skipped() {
            return skipped;
        }
    }
}
