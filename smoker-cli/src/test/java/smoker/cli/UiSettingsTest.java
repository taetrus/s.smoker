package smoker.cli;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import smoker.core.io.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class UiSettingsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private Path file() {
        return tmp.getRoot().toPath().resolve(UiSettings.FILE);
    }

    private String text() throws Exception {
        return new String(Files.readAllBytes(file()), StandardCharsets.UTF_8);
    }

    @Test
    public void noFileIsSystem() {
        assertEquals("system", new UiSettings(tmp.getRoot().toPath()).theme());
    }

    @Test
    public void aThemeIsKeptForANewObject() throws Exception {
        new UiSettings(tmp.getRoot().toPath()).setTheme("dark");
        assertEquals("dark", new UiSettings(tmp.getRoot().toPath()).theme());
        assertTrue(text(), text().contains("\"theme\"") && text().contains("dark"));
    }

    @Test
    public void systemRemovesTheKey() throws Exception {
        UiSettings s = new UiSettings(tmp.getRoot().toPath());
        s.setTheme("light");
        s.setTheme("system");
        assertFalse(text(), Json.parse(text()).getAsJsonObject().has("theme"));
        assertEquals("system", s.theme());
    }

    @Test
    public void unknownKeysStay() throws Exception {
        Files.write(file(), "{\"x\":1,\"theme\":\"dark\"}".getBytes(StandardCharsets.UTF_8));
        UiSettings s = new UiSettings(tmp.getRoot().toPath());
        s.setTheme("light");
        assertEquals(1, Json.parse(text()).getAsJsonObject().get("x").getAsInt());
        assertEquals("light", s.theme());
    }

    @Test
    public void aDamagedFileIsSystem() throws Exception {
        UiSettings s = new UiSettings(tmp.getRoot().toPath());
        Files.write(file(), "{".getBytes(StandardCharsets.UTF_8));
        assertEquals("system", s.theme());
        Files.write(file(), new byte[] {(byte) 0xFF});
        assertEquals("system", s.theme());
        s.setTheme("dark");
        assertEquals("dark", s.theme());
    }

    @Test
    public void anotherValueIsRefused() {
        UiSettings s = new UiSettings(tmp.getRoot().toPath());
        for (String bad : new String[] {"blue", null}) {
            try {
                s.setTheme(bad);
                fail(bad);
            } catch (IllegalArgumentException expected) {
                // as wanted
            } catch (Exception e) {
                fail(e.toString());
            }
        }
        assertFalse(Files.exists(file()));
    }
}
