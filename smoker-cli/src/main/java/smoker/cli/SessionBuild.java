package smoker.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Which build folder a run or a recording uses (WP-14, R-75). */
final class SessionBuild {

    /** The rule for the name of a build folder that the server lists (spec 10.2). */
    static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]{1,100}");
    private static final int MAX_LIST = 50;

    private SessionBuild() {}

    private static final class Entry {
        final String name;
        final long modified;

        Entry(String name, long modified) {
            this.name = name;
            this.modified = modified;
        }
    }

    /** The plain subfolders of build.dir with a good name, the newest first, at most 50. Throws no exception. */
    private static List<Entry> entries(SessionFile s) {
        List<Entry> r = new ArrayList<Entry>();
        if (s.buildDir == null) return r;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(s.buildDir)) {
            for (Path p : ds) {
                Path fn = p.getFileName();
                if (fn == null) continue;
                String name = fn.toString();
                if (!NAME.matcher(name).matches() || name.equals(".") || name.equals("..")) continue;
                if (!SessionRuns.isPlainDirectory(p)) continue;
                try {
                    r.add(new Entry(name, Files.getLastModifiedTime(p, LinkOption.NOFOLLOW_LINKS).toMillis()));
                } catch (IOException | RuntimeException e) {
                    // A folder that vanished: not listed.
                }
            }
        } catch (IOException | RuntimeException e) {
            return new ArrayList<Entry>();
        }
        Collections.sort(r, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int c = Long.compare(b.modified, a.modified);
                return c != 0 ? c : a.name.compareTo(b.name);
            }
        });
        return r.size() > MAX_LIST ? new ArrayList<Entry>(r.subList(0, MAX_LIST)) : r;
    }

    /** The answer of {@code GET .../builds} (spec 10.2). The field name "default" is a Java keyword. Throws no exception. */
    static JsonObject list(SessionFile s) {
        JsonObject o = new JsonObject();
        o.addProperty("token", hasToken(s));
        if (s.buildDefault != null) {
            JsonObject d = new JsonObject();
            Path fn = s.buildDefault.getFileName();
            d.addProperty("name", fn == null ? s.buildDefault.toString() : fn.toString());
            d.addProperty("path", s.buildDefault.toString());
            d.addProperty("exists", Files.isDirectory(s.buildDefault));
            o.add("default", d);
        }
        JsonArray a = new JsonArray();
        for (Entry e : entries(s)) {
            JsonObject x = new JsonObject();
            x.addProperty("name", e.name);
            x.addProperty("modifiedAt", e.modified);
            a.add(x);
        }
        o.add("list", a);
        return o;
    }

    /** The folder of a name that {@link #list} gives, or null. */
    static Path named(SessionFile s, String name) {
        if (name == null || s.buildDir == null) return null;
        for (Entry e : entries(s)) {
            if (e.name.equals(name)) return s.buildDir.resolve(name);
        }
        return null;
    }

    /** True when the suite file of the session has the token; false for a suite that cannot be read. */
    static boolean hasToken(SessionFile s) {
        try {
            return SuiteFile.read(s.suite, true).buildToken;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Checks the build name of a request of the browser (spec 10.1).
     *
     * @param prefix "run" or "record"
     * @param name   the name of the request: null or "" is the default
     * @return the folder of a listed name, or null for the default
     * @throws UiRecord.Invalid (400, field build) for a name that is not listed, a missing choice, or a suite without the token
     */
    static Path forRequest(String prefix, SessionFile s, String name) throws UiRecord.Invalid {
        boolean token = hasToken(s);
        if (name == null || name.isEmpty()) {
            if (token && s.buildDefault == null) throw new UiRecord.Invalid(prefix + ": choose a build", "build");
            return null;
        }
        if (!token) throw new UiRecord.Invalid(prefix + ": the suite file has no " + SuiteFile.BUILD_TOKEN, "build");
        Path p = named(s, name);
        if (p == null) throw new UiRecord.Invalid(prefix + ": the build " + name + " is not in the list", "build");
        return p;
    }

    /**
     * The build folder of a run, or null when the suite has no token and option is null.
     *
     * @param prefix  "run" or "record"
     * @param session null for {@code run --suite}
     * @param option  the text of {@code --build}, or null
     * @throws IllegalArgumentException with a text of the table of the design (section 7.3)
     */
    static Path resolve(String prefix, SuiteFile suite, SessionFile session, String option) {
        Path build;
        if (!suite.buildToken) {
            if (option != null) throw new IllegalArgumentException(prefix + ": --build needs the token " + SuiteFile.BUILD_TOKEN + " in the suite file");
            return null;
        }
        if (option != null) {
            try {
                if (option.isEmpty()) throw new java.nio.file.InvalidPathException(option, "empty");
                build = Paths.get(option);
            } catch (java.nio.file.InvalidPathException e) {
                throw new IllegalArgumentException(prefix + ": the build is not a folder: " + option + CodePage.questionMarkHint(option));
            }
        } else if (session != null && session.buildDefault != null) {
            build = session.buildDefault;
        } else {
            throw new IllegalArgumentException(prefix + ": the suite has " + SuiteFile.BUILD_TOKEN
                    + ": give --build, or set build.default in session.json");
        }
        build = build.toAbsolutePath().normalize();
        if (!Files.isDirectory(build)) throw new IllegalArgumentException(prefix + ": the build is not a folder: " + build);
        return build;
    }
}
