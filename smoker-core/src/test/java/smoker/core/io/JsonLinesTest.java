package smoker.core.io;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JsonLinesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void raw(Path f, String text) throws IOException {
        Files.write(f, text.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    @Test
    public void appendAndReadTwoLines() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        JsonLines.append(f, "{\"a\":1}");
        JsonLines.append(f, "{\"b\":2}");
        JsonLines.Reader r = new JsonLines.Reader(f);
        assertEquals(Arrays.asList("{\"a\":1}", "{\"b\":2}"), r.readNew());
        assertEquals(Files.size(f), r.offset());
    }

    @Test
    public void aLineWithoutALineEndIsNotReadUntilItIsComplete() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        raw(f, "{\"a\":1");
        JsonLines.Reader r = new JsonLines.Reader(f);
        assertEquals(Collections.<String>emptyList(), r.readNew());
        raw(f, "}\n");
        assertEquals(Collections.singletonList("{\"a\":1}"), r.readNew());
    }

    @Test
    public void readNewGivesOnlyTheNewLines() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        JsonLines.append(f, "one");
        JsonLines.Reader r = new JsonLines.Reader(f);
        assertEquals(Collections.singletonList("one"), r.readNew());
        assertEquals(Collections.<String>emptyList(), r.readNew());
        JsonLines.append(f, "two");
        assertEquals(Collections.singletonList("two"), r.readNew());
    }

    @Test
    public void aMissingFileGivesNoLine() throws Exception {
        JsonLines.Reader r = new JsonLines.Reader(tmp.getRoot().toPath().resolve("none.jsonl"));
        assertEquals(Collections.<String>emptyList(), r.readNew());
        assertEquals(0L, r.offset());
    }

    @Test
    public void aFileThatWasReplacedIsReadFromByte0() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        JsonLines.append(f, "first line");
        JsonLines.append(f, "second line");
        JsonLines.Reader r = new JsonLines.Reader(f);
        assertEquals(2, r.readNew().size());
        Files.delete(f);
        JsonLines.append(f, "new");
        assertEquals(Collections.singletonList("new"), r.readNew());
    }

    @Test
    public void aFileThatReturnsAfterItWasMissingIsReadFromByte0() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        JsonLines.append(f, "short");
        JsonLines.Reader r = new JsonLines.Reader(f);
        assertEquals(1, r.readNew().size());
        Files.delete(f);
        assertEquals(Collections.<String>emptyList(), r.readNew());
        JsonLines.append(f, "a much longer first line than before");
        JsonLines.append(f, "second");
        assertEquals(Arrays.asList("a much longer first line than before", "second"), r.readNew());
    }

    // The delete proves the rule only on Windows (the Windows CI runs it); POSIX deletes an open file.
    @Test
    public void noHandleStaysOpenAfterARead() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        JsonLines.append(f, "x");
        JsonLines.Reader r = new JsonLines.Reader(f);
        assertEquals(1, r.readNew().size());
        Files.delete(f);
        assertEquals(Collections.<String>emptyList(), r.readNew());
    }

    @Test
    public void aLineOver64KbIsSkippedAndTheNextLineComes() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i <= JsonLines.MAX_LINE; i++) {
            big.append('x');
        }
        JsonLines.append(f, big.toString());
        JsonLines.append(f, "next");
        JsonLines.Reader r = new JsonLines.Reader(f);
        assertEquals(Collections.singletonList("next"), r.readNew());
        assertEquals(1, r.skipped());
    }

    @Test
    public void aReaderWithItsOwnLimitReadsALongerLineAndSkipsALineOverIt() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i <= JsonLines.MAX_LINE; i++) {
            big.append('x');
        }
        JsonLines.append(f, big.toString());
        JsonLines.append(f, "abcdef");
        JsonLines.append(f, "abc");
        JsonLines.Reader r = new JsonLines.Reader(f, 0, 2 * JsonLines.MAX_LINE);
        assertEquals(Arrays.asList(big.toString(), "abcdef", "abc"), r.readNew());
        assertEquals(0, r.skipped());
        JsonLines.Reader small = new JsonLines.Reader(f, 0, 5);
        assertEquals(Collections.singletonList("abc"), small.readNew());
        assertEquals(2, small.skipped());
    }

    @Test
    public void utf8TextComesBack() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        JsonLines.append(f, "grüße …");
        assertEquals(Collections.singletonList("grüße …"),
                new JsonLines.Reader(f).readNew());
    }

    @Test
    public void appendRefusesALineEnd() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        for (String bad : new String[]{"a\nb", "a\rb"}) {
            try {
                JsonLines.append(f, bad);
                fail("no exception");
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
        assertTrue(!Files.exists(f));
    }

    @Test
    public void crlfLineEndsGiveTheLineWithoutCr() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        raw(f, "one\r\ntwo\r\n");
        assertEquals(Arrays.asList("one", "two"), new JsonLines.Reader(f).readNew());
    }

    @Test
    public void aReaderMadeAtAnOffsetGivesOnlyTheLinesAfterIt() throws Exception {
        Path f = tmp.getRoot().toPath().resolve("e.jsonl");
        raw(f, "one\ntwo\n");
        long size = Files.size(f);
        JsonLines.Reader r = new JsonLines.Reader(f, size);
        assertEquals(size, r.offset());
        assertEquals(Collections.<String>emptyList(), r.readNew());
        raw(f, "three\n");
        assertEquals(Collections.singletonList("three"), r.readNew());
    }
}
