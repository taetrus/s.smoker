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
 */
public final class FakeApp {

    private FakeApp() {}

    public static void main(String[] args) throws Exception {
        String cfg = null;
        boolean noAnswer = false;
        for (String a : args) {
            if ("--exit".equals(a)) return;
            if ("--no-answer".equals(a)) noAnswer = true;
            int at = a.indexOf("config=");
            if (at >= 0) cfg = a.substring(at + "config=".length());
        }
        System.out.println("pid " + ProcessIds.ownPid());
        System.out.flush();
        if (!noAnswer && cfg != null) {
            Map<String, String> c = ConfigFile.read(Paths.get(cfg));
            FileChannel ch = FileChannel.open(Paths.get(c.get("appLock")), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            if (ch.tryLock() == null) throw new IOException("lock held");
            String json = "{\"ok\":true,\"state\":\"idle\",\"agentId\":\"" + c.get("agentId") + "\",\"java\":\""
                    + System.getProperty("java.version") + "\",\"pid\":" + ProcessIds.ownPid() + "}";
            Path ack = Paths.get(c.get("ack"));
            Path tmp = ack.resolveSibling(ack.getFileName() + ".tmp");
            Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, ack, StandardCopyOption.REPLACE_EXISTING);
        }
        Thread.sleep(120000);
    }
}
