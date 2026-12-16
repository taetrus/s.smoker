package smoker.agent;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.model.RunResult;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** WP-04, F-08, R-10a: a log file is read to its end before a step closes. */
public class LogTailerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Observations obs;
    private Path file;

    @Before
    public void setUp() throws Exception {
        obs = new Observations(new AgentConfig());
        file = tmp.getRoot().toPath().resolve("app.log");
    }

    @After
    public void tearDown() {
        obs.stop();
    }

    private void append(String text, Charset cs) throws Exception {
        Files.write(file, text.getBytes(cs), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private List<RunResult.LogHit> all() {
        return obs.takeHits(Long.MIN_VALUE, Long.MAX_VALUE);
    }

    /** F-47: Logback renames the log file at a rollover. On Windows a file that is open for a read can refuse that. */
    @Test
    public void theApplicationCanRenameTheFileDuringARead() throws Exception {
        append("a line\n", StandardCharsets.UTF_8);
        Path rolled = file.resolveSibling("app.1.log");
        java.nio.channels.FileChannel in = LogTailer.open(file);
        try {
            assertTrue("rename", file.toFile().renameTo(rolled.toFile()));
            assertEquals(7, in.size());
        } finally {
            in.close();
        }
        assertFalse(Files.exists(file));
    }

    @Test(timeout = 20000)
    public void r10aHundredRepetitions() throws Exception {
        append("", StandardCharsets.UTF_8);
        obs.tail(file, StandardCharsets.UTF_8);
        SimpleDateFormat hms = new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT);
        for (int i = 0; i < 100; i++) {
            long from = System.currentTimeMillis();
            long t;
            do {
                t = System.currentTimeMillis();
            } while (t <= from); // window (from, to]: the line time must be after from
            append(hms.format(new Date(t)) + " [main] ERROR t - step " + i + "\n", StandardCharsets.UTF_8);
            List<RunResult.LogHit> hits = obs.takeHits(from, System.currentTimeMillis());
            assertEquals("repetition " + i, 1, hits.size());
            assertTrue(hits.get(0).line, hits.get(0).line.endsWith(" - step " + i));
            assertEquals("file:app.log", hits.get(0).source);
        }
    }

    @Test
    public void fileCreatedAfterStartIsReadFromZero() throws Exception {
        obs.tail(file, StandardCharsets.UTF_8);
        append("ERROR one\nERROR two\n", StandardCharsets.UTF_8);
        assertEquals(2, all().size());
    }

    @Test
    public void existingFileIsReadFromItsEnd() throws Exception {
        append("ERROR one\nERROR two\nERROR three\n", StandardCharsets.UTF_8);
        obs.tail(file, StandardCharsets.UTF_8);
        assertTrue(all().isEmpty());
        append("ERROR four\n", StandardCharsets.UTF_8);
        List<RunResult.LogHit> hits = all();
        assertEquals(1, hits.size());
        assertEquals("ERROR four", hits.get(0).line);
    }

    @Test
    public void rotatedFileIsReadFromTheStart() throws Exception {
        obs.tail(file, StandardCharsets.UTF_8);
        append("ERROR one, a long line\nERROR two, a long line\n", StandardCharsets.UTF_8);
        assertEquals(2, all().size());
        Files.write(file, "ERROR new\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.TRUNCATE_EXISTING);
        List<RunResult.LogHit> hits = all();
        assertEquals(1, hits.size());
        assertEquals("ERROR new", hits.get(0).line);
        assertTrue(all().isEmpty());
    }

    /** F-48: the new file is already larger than the read position in the old one. Its start must still be read. */
    @Test
    public void aNewFileThatIsLargerThanTheOldPositionIsReadFromTheStart() throws Exception {
        obs.tail(file, StandardCharsets.UTF_8);
        append("ERROR one\n", StandardCharsets.UTF_8);
        assertEquals(1, all().size());
        Files.move(file, file.resolveSibling("app.1.log"));
        append("ERROR new, a line that is longer than the old file\n", StandardCharsets.UTF_8);
        List<RunResult.LogHit> hits = all();
        assertEquals(1, hits.size());
        assertEquals("ERROR new, a line that is longer than the old file", hits.get(0).line);
        assertTrue(all().isEmpty());
    }

    /** F-48: a file that only grows keeps its start. Each line is read one time. */
    @Test
    public void aFileThatGrowsIsNotReadAgain() throws Exception {
        obs.tail(file, StandardCharsets.UTF_8);
        append("ERR", StandardCharsets.UTF_8);   // a part line: the start of the file is shorter than the fingerprint
        assertTrue(all().isEmpty());
        append("OR one\n", StandardCharsets.UTF_8);
        assertEquals(1, all().size());
        for (int i = 0; i < 20; i++) append("ERROR more " + i + "\n", StandardCharsets.UTF_8);
        assertEquals(20, all().size());
    }

    @Test(timeout = 10000)
    public void tailerKeepsReadingAfterAThrowingLine() throws Exception {
        append("", StandardCharsets.UTF_8);
        final List<String> seen = Collections.synchronizedList(new ArrayList<String>());
        Consumer<LogEvent> sink = new Consumer<LogEvent>() {
            @Override
            public void accept(LogEvent e) {
                if (e.firstLine().startsWith("boom")) throw new IllegalStateException("user regex");
                seen.add(e.firstLine());
            }
        };
        LogTailer t = new LogTailer(file, StandardCharsets.UTF_8,
                new EventJoiner("file:app.log", LogPattern.compile(LogPattern.DEFAULT), true, sink));
        t.start();
        try {
            append("boom\nERROR a\nERROR b\n", StandardCharsets.UTF_8); // "ERROR a" closes "boom": the sink throws
            while (!seen.contains("ERROR a")) Thread.sleep(20);         // the poll thread read on
            append("ERROR c\n", StandardCharsets.UTF_8);
            while (!seen.contains("ERROR b")) Thread.sleep(20);         // the poll thread is still alive
            assertTrue(t.isAlive());
        } finally {
            t.stopTailing();
        }
    }

    @Test
    public void longLineIsReadInParts() throws Exception {
        obs.tail(file, StandardCharsets.UTF_8);
        StringBuilder text = new StringBuilder("ERROR ");
        for (int i = 0; i < 100 * 1024; i++) text.append('a'); // no line feed
        append(text.toString(), StandardCharsets.UTF_8);
        List<RunResult.LogHit> hits = all();
        assertEquals(1, hits.size());
        assertTrue(hits.get(0).line.startsWith("ERROR aaa"));
    }

    @Test
    public void charset() throws Exception {
        // Windows-1254 (Turkish ANSI code page) holds the letter; windows-1252 does not.
        Charset cs = Charset.forName("windows-1254");
        obs.tail(file, cs);
        append("ERROR ğ\r\n", cs);
        List<RunResult.LogHit> hits = all();
        assertEquals(1, hits.size());
        assertEquals("ERROR ğ", hits.get(0).line);
        assertFalse(hits.get(0).source.startsWith("late:"));
    }
}
