package smoker.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import smoker.core.io.Json;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * The settings of the user of {@code ui}: {@code <home>/settings.json} (WP-16, R-67). Today one key: {@code theme}
 * ({@code system}, {@code dark} or {@code light}). The key {@code system} is not written. Unknown keys stay.
 * A missing or damaged file gives {@code system}; the next write replaces a damaged file.
 */
final class UiSettings {
    static final String FILE = "settings.json";

    private final Path file;
    /** The last line about a damaged file; the same damage gives no second line (final review M-5). */
    private String reported;

    UiSettings(Path home) {
        this.file = home.resolve(FILE);
    }

    synchronized String theme() {
        JsonObject o = read();
        if (o == null || !o.has("theme")) return "system";
        JsonElement t = o.get("theme");
        if (t.isJsonPrimitive() && t.getAsJsonPrimitive().isString()) {
            String v = t.getAsString();
            if (v.equals("dark") || v.equals("light")) return v;
        }
        return "system";
    }

    /** @throws IllegalArgumentException for a value other than {@code system}, {@code dark} or {@code light} */
    synchronized void setTheme(String theme) throws IOException {
        if (!"system".equals(theme) && !"dark".equals(theme) && !"light".equals(theme)) {
            throw new IllegalArgumentException("settings: the theme must be system, dark or light");
        }
        JsonObject o = read();
        if (o == null) o = new JsonObject();
        if (theme.equals("system")) o.remove("theme");
        else o.addProperty("theme", theme);
        Files.createDirectories(file.getParent());
        Json.writeAtomic(file, o);
    }

    /** The object of the file, or null when the file is missing or damaged. A damage gives one line, not one at each read. */
    private JsonObject read() {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            reported = null;
            return null;
        } catch (IOException e) {
            return damaged("(" + e + ")");
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JsonElement tree = Json.parse(text);
            reported = null;
            return tree != null && tree.isJsonObject() ? tree.getAsJsonObject() : null;
        } catch (CharacterCodingException e) {
            return damaged("(not valid UTF-8)");
        } catch (RuntimeException e) {
            return damaged("(not valid JSON)");
        }
    }

    private JsonObject damaged(String why) {
        String line = "ui: settings.json was not readable " + why;
        if (!line.equals(reported)) System.err.println(line);
        reported = line;
        return null;
    }
}
