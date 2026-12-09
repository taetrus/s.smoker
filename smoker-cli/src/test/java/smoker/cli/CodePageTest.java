package smoker.cli;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.Test;

public class CodePageTest {

    private static final Charset CP1252 = Charset.forName("windows-1252");

    @Test
    public void code1252DoesNotCarryTheTurkishG() {
        assertEquals(0x11F, CodePage.firstNotCarried("Çağrı Ö", CP1252));
    }

    @Test
    public void code1254CarriesIt() {
        assertEquals(-1, CodePage.firstNotCarried("Çağrı Ö", Charset.forName("windows-1254")));
    }

    @Test
    public void anUnknownCharsetCarriesEachText() {
        assertEquals(-1, CodePage.firstNotCarried("ğ", null));
        assertNull(CodePage.agentJarProblem("run", Paths.get("/a/ğ/x.jar"), null));
    }

    @Test
    public void theTextOfTheAgentJar() {
        Path jar = Paths.get("/tmp/Çağrı/smoker-agent.jar").toAbsolutePath();
        assertEquals("run: the code page windows-1252 of this PC cannot carry the character U+11F in the path of the agent jar: "
                + jar + ". Put smoker-agent.jar in a folder with an ASCII path.",
                CodePage.agentJarProblem("run", jar, CP1252));
    }

    @Test
    public void theCallLimit() {
        Path jar = Paths.get("/j/a.jar").toAbsolutePath();
        Path cfg = Paths.get("/c/agent.cfg").toAbsolutePath();
        int base = (jar + "=").length();
        StringBuilder ok = new StringBuilder();
        for (int i = 0; i < 1000 - base; i++) ok.append('x');
        assertNull(CodePage.callTooLong(jar, ok.toString(), cfg, CP1252));
        assertEquals("the call of the agent has 1001 bytes and the limit is 1000: use a shorter folder path (" + cfg + ")",
                CodePage.callTooLong(jar, ok + "x", cfg, CP1252));
    }
}
