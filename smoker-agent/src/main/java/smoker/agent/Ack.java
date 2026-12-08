package smoker.agent;

import com.google.gson.JsonObject;

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The answer file of a call (WP-15, spec 6.2): one JSON object, written to {@code <file>.tmp} and moved over
 * {@code <file>}. It loads no AWT class.
 */
final class Ack {

    private Ack() {}

    /**
     * @param file the answer file; null does nothing
     * @param state {@code idle} or {@code job}; null leaves the field out
     * @param agentId the identity of the agent; null leaves the field out
     * @param error the text for {@code ok} false; null leaves the field out
     */
    static void write(Path file, boolean ok, String state, String agentId, String error) {
        if (file == null) return;
        JsonObject o = new JsonObject();
        o.addProperty("ok", ok);
        if (state != null) o.addProperty("state", state);
        if (agentId != null) o.addProperty("agentId", agentId);
        o.addProperty("java", System.getProperty("java.version"));
        o.addProperty("pid", pid());
        if (error != null) o.addProperty("error", error);
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, o.toString().getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            System.err.println("[smoker] cannot write the answer file " + file + ": " + e);
        }
    }

    /** The number before {@code @} in the name of the runtime MX bean (it operates on Java 8). */
    private static long pid() {
        String name = ManagementFactory.getRuntimeMXBean().getName();
        int at = name.indexOf('@');
        try {
            return Long.parseLong(at > 0 ? name.substring(0, at) : name);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
