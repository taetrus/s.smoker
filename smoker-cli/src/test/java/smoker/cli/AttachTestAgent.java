package smoker.cli;

import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** A test agent: it writes its argument to the file named by the system property {@code attach.out}. */
public final class AttachTestAgent {
    private AttachTestAgent() {}

    public static void agentmain(String argument, Instrumentation inst) throws Exception {
        Files.write(Paths.get(System.getProperty("attach.out")), argument.getBytes(StandardCharsets.UTF_8));
    }
}
