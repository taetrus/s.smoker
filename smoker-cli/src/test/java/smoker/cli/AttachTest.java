package smoker.cli;

import org.junit.Assume;
import org.junit.Test;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Paths;
import java.util.List;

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
}
