package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import smoker.core.io.ArgCode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AgentOptionTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void aPlainPathKeepsConfig() {
        Path jar = Paths.get("/opt/smoker/smoker-agent.jar");
        Path file = Paths.get("/tmp/a b/agent.cfg");
        List<String> cmd = AppLaunch.appCommand("java -jar app.jar", jar, file);
        assertEquals(Arrays.asList("java", "-javaagent:" + jar + "=config=" + file.toAbsolutePath(), "-jar", "app.jar"), cmd);
    }

    @Test
    public void eachWordAfterTheJarIsPlain() {
        Path jar = Paths.get("/opt/smoker/smoker-agent.jar");
        Path file = tmp.getRoot().toPath().resolve("Çağrı Ö Š").resolve("agent.cfg");
        List<String> cmd = AppLaunch.appCommand("java -jar app.jar", jar, file);
        String prefix = "-javaagent:" + jar + "=configEncoded=";
        assertTrue(cmd.get(1), cmd.get(1).startsWith(prefix));
        String text = cmd.get(1).substring(prefix.length());
        assertTrue(ArgCode.plain(text));
        assertEquals(file.toAbsolutePath().toString(), ArgCode.decode(text));
    }

    @Test
    public void theTokenSetsThePlaceOfTheOption() {
        Path jar = Paths.get("/opt/smoker/smoker-agent.jar");
        Path file = Paths.get("/tmp/agent.cfg");
        List<String> cmd = AppLaunch.appCommand("p2.exe -vmargs {agent} -Dx=1", jar, file);
        assertEquals(Arrays.asList("p2.exe", "-vmargs", "-javaagent:" + jar + "=config=" + file.toAbsolutePath(), "-Dx=1"), cmd);
    }
}
