package smoker.cli;

import smoker.core.io.ConfigFile;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;

/**
 * A fake application for {@code AppCommandTest}. It reads {@code config=<file>} from one of its arguments (the JVM gives an agent option
 * like this; here it is a plain argument), locks {@code appLock}, writes the answer file in the format of {@code smoker.agent.Ack} and
 * sleeps. {@code --no-answer} only sleeps. {@code --exit} ends at once.
 * {@code --attachable=<file>} starts with no agent: the process polls the hand-over file, whose text is {@code config=<file>} (the fake
 * attacher of the test writes it, as {@code loadAgent} gives the argument). Then it acts as the agent: {@code idle} takes the lock,
 * {@code leave} frees it and the process lives on, {@code stop} frees it and ends.
 */
public final class FakeApp {

    /** {@code --answer-pid=<n>}: the pid that the answer file names, in place of the own pid (a test of a wrong answer). */
    private static long answerPid = -1;

    private FakeApp() {}

    public static void main(String[] args) throws Exception {
        String cfg = null;
        String handOver = null;
        boolean noAnswer = false;
        for (String a : args) {
            if ("--exit".equals(a)) return;
            if ("--no-answer".equals(a)) noAnswer = true;
            if (a.startsWith("--answer-pid=")) answerPid = Long.parseLong(a.substring("--answer-pid=".length()));
            if (a.startsWith("--attachable=")) handOver = a.substring("--attachable=".length());
            int at = a.indexOf("config=");
            if (at >= 0 && !a.startsWith("--attachable=")) cfg = a.substring(at + "config=".length());
        }
        System.out.println("pid " + ProcessIds.ownPid());
        System.out.flush();
        if (handOver != null) {
            attachable(Paths.get(handOver));
            return;
        }
        FileChannel keep = null;
        if (!noAnswer && cfg != null) keep = answer(Paths.get(cfg), null);
        Thread.sleep(120000);
        if (keep != null) keep.close();
    }

    private static FileChannel answer(Path cfg, FileChannel held) throws IOException {
        Map<String, String> c = ConfigFile.read(cfg);
        String mode = c.get("mode");
        FileChannel ch = held;
        if (c.get("appLock") != null && "idle".equals(mode) && ch == null) {
            ch = FileChannel.open(Paths.get(c.get("appLock")), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            if (ch.tryLock() == null) throw new IOException("lock held");
        }
        if (("leave".equals(mode) || "stop".equals(mode)) && ch != null) {
            ch.close();
            ch = null;
        }
        String json = "{\"ok\":true,\"state\":\"idle\",\"agentId\":\"" + c.get("agentId") + "\",\"java\":\""
                + System.getProperty("java.version") + "\",\"pid\":" + (answerPid > 0 ? answerPid : ProcessIds.ownPid()) + "}";
        Path ack = Paths.get(c.get("ack"));
        Path tmp = ack.resolveSibling(ack.getFileName() + ".tmp");
        Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
        Files.move(tmp, ack, StandardCopyOption.REPLACE_EXISTING);
        return ch;
    }

    private static void attachable(Path handOver) throws Exception {
        FileChannel ch = null;
        for (int i = 0; i < 2400; i++) {
            if (Files.isRegularFile(handOver)) {
                String text = new String(Files.readAllBytes(handOver), StandardCharsets.UTF_8).trim();
                Files.delete(handOver);
                Path cfg = Paths.get(text.substring(text.indexOf("config=") + "config=".length()));
                String mode = ConfigFile.read(cfg).get("mode");
                ch = answer(cfg, ch);
                if ("stop".equals(mode)) return;
            }
            Thread.sleep(50);
        }
    }
}
