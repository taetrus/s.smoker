package smoker.cli;

import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.Properties;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AttachTest {

    private static long ownPid() {
        String n = ManagementFactory.getRuntimeMXBean().getName();
        return Long.parseLong(n.substring(0, n.indexOf('@')));
    }

    @Test
    public void availableOnTheJdkOfTheBuild() {
        Assume.assumeFalse(System.getProperty("java.version").startsWith("1."));
        assertTrue(Attach.available());
    }

    @Test
    public void theListHasThisJvm() throws Exception {
        Assume.assumeTrue(Attach.available());
        List<Attach.Vm> vms = Attach.jdk().list();
        long me = ownPid();
        boolean found = false;
        for (Attach.Vm v : vms) {
            assertNotNull(v.name);
            assertTrue(v.name.length() <= 200);
            if (v.pid == me) found = true;
        }
        assertTrue("own pid " + me + " in " + vms.size() + " entries", found);
        assertTrue(vms.size() <= 100);
    }

    @Test
    public void thePropertiesOfThisJvmCannotBeRead() throws Exception {
        Assume.assumeTrue(Attach.available());
        try {
            Attach.jdk().properties(ownPid());
            Assume.assumeTrue("self attach is allowed on this JVM", false);
        } catch (IOException e) {
            assertNotNull(e.getMessage());
            assertFalse(e.getMessage(), e.getMessage().contains("Exception"));
            assertFalse(e.getMessage(), e.getMessage().contains("com.sun"));
        }
    }

    @Test
    public void aLoadToTheOwnJvmIsAnIoExceptionWithoutAClassName() throws Exception {
        Assume.assumeTrue(Attach.available());
        try {
            Attach.jdk().load(ownPid(), Paths.get("no-such.jar"), "x");
            fail();
        } catch (IOException e) {
            assertNotNull(e.getMessage());
            assertFalse(e.getMessage(), e.getMessage().contains("com.sun"));
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Process child;

    @After
    public void killChild() {
        if (child != null) child.destroyForcibly();
    }

    /** Starts the child JVM and waits until it shows in the list. */
    private long startChild(Path out) throws Exception {
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        child = new ProcessBuilder(java, "-Dattach.out=" + out, "-cp", System.getProperty("java.class.path"),
                AttachChild.class.getName()).redirectErrorStream(true).redirectOutput(
                        ProcessBuilder.Redirect.to(tmp.newFile("child.log"))).start();
        long pid = pidOf(child);
        long end = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < end) {
            for (Attach.Vm v : Attach.jdk().list()) if (v.pid == pid) return pid;
            Thread.sleep(100);
        }
        fail("the child JVM " + pid + " is not in the list");
        return pid;
    }

    private static long pidOf(Process p) throws Exception {
        Object h = Process.class.getMethod("pid").invoke(p);
        return ((Long) h).longValue();
    }

    @Test
    public void thePropertiesOfAnotherJvmAreRead() throws Exception {
        Assume.assumeTrue(Attach.available());
        long pid = startChild(tmp.getRoot().toPath().resolve("out.txt"));
        Properties p = Attach.jdk().properties(pid);
        assertEquals(System.getProperty("java.version"), p.getProperty("java.version"));
    }

    @Test
    public void anAgentLoadReachesAnotherJvm() throws Exception {
        Assume.assumeTrue(Attach.available());
        Path out = tmp.getRoot().toPath().resolve("out.txt");
        long pid = startChild(out);
        Path jar = tmp.getRoot().toPath().resolve("test-agent.jar");
        Manifest mf = new Manifest();
        mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        mf.getMainAttributes().putValue("Agent-Class", AttachTestAgent.class.getName());
        String res = AttachTestAgent.class.getName().replace('.', '/') + ".class";
        JarOutputStream o = new JarOutputStream(Files.newOutputStream(jar), mf);
        try {
            o.putNextEntry(new JarEntry(res));
            InputStream in = AttachTestAgent.class.getClassLoader().getResourceAsStream(res);
            try {
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            } finally {
                in.close();
            }
            o.closeEntry();
        } finally {
            o.close();
        }
        Path cfg = tmp.getRoot().toPath().resolve("\u00c7a\u011fr\u0131 \u00d6 x").resolve("a.cfg");
        String arg = AgentCall.argument(cfg);
        try {
            Attach.jdk().load(pid, jar, arg);
        } catch (Attach.NoAnswerCode e) {
            // allowed
        }
        assertTrue(Files.exists(out));
        String got = new String(Files.readAllBytes(out), StandardCharsets.UTF_8);
        assertEquals(arg, got);
        assertTrue(got, got.startsWith("configEncoded="));
        assertEquals(cfg.toAbsolutePath().toString(),
                smoker.core.io.ArgCode.decode(got.substring("configEncoded=".length())));
    }
}
