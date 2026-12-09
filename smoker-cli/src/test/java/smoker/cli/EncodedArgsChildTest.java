package smoker.cli;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.ArgCode;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A real child JVM of the CLI reads an argument outside ASCII through {@code --encoded-args} (F-36, R-86). */
public class EncodedArgsChildTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final class Result {
        int code;
        String output;
    }

    /** The Java of this JVM ({@code java.home}); the child is a child of this test and ends by itself. */
    private static Result child(List<String> jvmOptions, List<String> words) throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "java");
        cmd.addAll(jvmOptions);
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add("smoker.cli.Main");
        cmd.addAll(words);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getOutputStream().close();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        InputStream in = p.getInputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
        if (!p.waitFor(60, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new AssertionError("the child did not end");
        }
        Result r = new Result();
        r.code = p.exitValue();
        r.output = new String(out.toByteArray(), StandardCharsets.UTF_8);
        return r;
    }

    private Path folderWithAnAgentOption() throws Exception {
        Path dir = Files.createDirectories(tmp.getRoot().toPath().resolve("Çağrı Ö Š"));
        Files.write(dir.resolve("eclipse.ini"),
                Arrays.asList("-vmargs", "-javaagent:C:\\smoker\\smoker-agent.jar=config=x.cfg"), StandardCharsets.UTF_8);
        return dir;
    }

    @Test
    public void aChildReadsAFolderOutsideAscii() throws Exception {
        Path dir = folderWithAnAgentOption();
        Result r = child(new ArrayList<String>(), ArgCode.encodeArgs(Arrays.asList("check-release", dir.toString())));
        assertEquals(r.output, 1, r.code);
        assertTrue(r.output, r.output.contains("eclipse.ini:2: -javaagent:"));
    }

    @Test
    public void aChildWithAnAsciiArgumentEncodingReadsTheFolder() throws Exception {
        Assume.assumeTrue(System.getProperty("java.version").startsWith("1.8"));
        Path dir = folderWithAnAgentOption();
        List<String> ascii = Arrays.asList("-Dsun.jnu.encoding=US-ASCII");
        Result r = child(ascii, ArgCode.encodeArgs(Arrays.asList("check-release", dir.toString())));
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
        if (windows) {
            // The file API of Windows takes Unicode names, so the child reads the folder.
            assertEquals(r.output, 1, r.code);
            assertTrue(r.output, r.output.contains("eclipse.ini:2: -javaagent:"));
        } else {
            // On POSIX the file API uses sun.jnu.encoding too, so the child cannot open the folder; it must name it right.
            assertTrue(r.output, r.output.contains(dir.toString()));
        }
        Result plain = child(ascii, Arrays.asList("check-release", dir.toString()));
        assertEquals("the option forces the defect: " + plain.output, 2, plain.code);
        assertTrue(plain.output, !plain.output.contains(dir.toString()));
    }

    @Test
    public void aBadEncodedArgumentGivesExitCode2() throws Exception {
        Result r = child(new ArrayList<String>(), Arrays.asList(ArgCode.MARK, "check-release", "%zz"));
        assertEquals(r.output, 2, r.code);
        assertTrue(r.output, r.output.contains("--encoded-args: not in the encoded form: %zz"));
    }

    @Test
    public void theCatchOfMainGivesExitCode2ForAPathThatIsNotAPath() throws Exception {
        Result r = child(new ArrayList<String>(), Arrays.asList(ArgCode.MARK, "approve", "--run", "a%00b", "--scenario", "x"));
        assertEquals(r.output, 2, r.code);
        assertTrue(r.output, r.output.contains("a?b is not a path."));
        assertFalse(r.output, r.output.contains("Exception"));
    }
}
