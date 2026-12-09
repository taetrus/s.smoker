package smoker.cli;

import com.google.gson.JsonElement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.function.BooleanSupplier;

import smoker.core.io.ArgCode;
import smoker.core.io.ConfigFile;
import smoker.core.io.Json;

/** The call of the agent in a running application and the read of its answer file (WP-15, R-80, spec 6.2). */
final class AgentCall {

    static final long POLL_MS = 50;

    private AgentCall() {}

    /** The answer file of the agent. */
    static final class Answer {
        boolean ok;
        String state;
        String agentId;
        String java;
        long pid;
        String error;
    }

    /** The call failed. The message is for the user. */
    static final class Failed extends IOException {
        private static final long serialVersionUID = 1L;

        Failed(String message) {
            super(message);
        }
    }

    /**
     * The agent argument: {@code config=<path>} for a plain (ASCII) absolute path, else {@code configEncoded=<encoded path>} (R-86).
     */
    static String argument(Path cfgFile) {
        String path = cfgFile.toAbsolutePath().toString();
        return ArgCode.plain(path) ? "config=" + path : "configEncoded=" + ArgCode.encode(path);
    }

    /** SHA-256 of the bytes of the agent jar, 64 lower-case hex characters. */
    static String agentId(Path agentJar) throws IOException {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(agentJar));
            StringBuilder b = new StringBuilder();
            for (byte x : d) {
                b.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
            }
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("no SHA-256 in this Java");
        }
    }

    /**
     * Writes the configuration file, deletes the answer file, loads the agent and waits for the answer.
     * The map gets the keys {@code ack} and {@code agentId}.
     *
     * @throws Failed for {@code ok} false, for no answer in the limit and for a load error without an answer
     */
    static Answer call(Attach.Attacher a, long pid, Path agentJar, Path cfgFile, Map<String, String> cfg,
                       Path ackFile, long limitMs) throws IOException {
        String tooLong = CodePage.callTooLong(agentJar, argument(cfgFile), cfgFile, CodePage.ofThisPc());
        if (tooLong != null) throw new Failed(tooLong);
        cfg.put("ack", ackFile.toAbsolutePath().toString());
        cfg.put("agentId", agentId(agentJar));
        Path parent = cfgFile.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        ConfigFile.write(cfgFile, cfg);
        Files.deleteIfExists(ackFile);
        IOException loadError = null;
        try {
            a.load(pid, agentJar, argument(cfgFile));
        } catch (Attach.NoAnswerCode e) {
            // the agent may have answered: the file decides
        } catch (IOException e) {
            loadError = e;
        }
        if (loadError == null) return await(ackFile, limitMs);
        try {
            return await(ackFile, Math.min(limitMs, 500));
        } catch (Failed noAnswer) {
            throw new Failed(loadError.getMessage());
        }
    }

    /**
     * Waits for the answer file. A file that is not yet whole JSON is read again.
     * The caller has deleted the old file before the call.
     */
    static Answer await(Path ackFile, long limitMs) throws IOException {
        return await(ackFile, limitMs, null);
    }

    /**
     * As {@link #await(Path, long)}. {@code ended} tells that the process of the application ended; the file is read one more time,
     * then the wait stops with {@code the application ended before the agent answered}.
     */
    static Answer await(Path ackFile, long limitMs, BooleanSupplier ended) throws IOException {
        long end = System.nanoTime() + limitMs * 1000000L;
        while (true) {
            Answer r = read(ackFile);
            if (r == null && ended != null && ended.getAsBoolean()) {
                r = read(ackFile);
                if (r == null) throw new Failed("the application ended before the agent answered");
            }
            if (r != null) {
                if (!r.ok) throw new Failed(r.error == null ? "the agent refused the call" : r.error);
                return r;
            }
            if (System.nanoTime() >= end) break;
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new Failed("no answer of the agent in " + ((limitMs + 999) / 1000) + " s");
    }

    private static Answer read(Path f) {
        try {
            if (!Files.isRegularFile(f)) return null;
            String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            JsonElement t = Json.parse(text);
            if (t == null || !t.isJsonObject()) return null;
            return Json.fromTree(t, Answer.class);
        } catch (Exception e) {
            return null;
        }
    }
}
