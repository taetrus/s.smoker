package smoker.cli;

import com.google.gson.annotations.SerializedName;
import smoker.core.io.Json;
import smoker.core.model.LintEntry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The lint baseline file (WP-07, R-41): the lint results that a team accepts. Only {@code key} is read back; the
 * other fields help a person who reads the file or a diff.
 */
final class LintBaseline {

    int version = 1;
    List<Entry> entries;

    static final class Entry {
        String key;
        String window;
        @SerializedName("class")
        String runtimeClass;
        String field;
        String type;
        String text;
        String proposedName;
    }

    /** One entry for each baseline key (the first entry wins), sorted by key. */
    static LintBaseline of(List<LintEntry> lint) {
        LintBaseline b = new LintBaseline();
        b.entries = new ArrayList<Entry>();
        Set<String> seen = new HashSet<String>();
        for (LintEntry e : lint) {
            String key = Lint.baselineKey(e);
            if (!seen.add(key)) continue;
            Entry n = new Entry();
            n.key = key;
            n.window = e.window;
            n.runtimeClass = e.runtimeClass;
            n.field = e.field;
            n.type = e.type;
            n.text = e.text;
            n.proposedName = e.proposedName;
            b.entries.add(n);
        }
        Collections.sort(b.entries, new Comparator<Entry>() {
            public int compare(Entry x, Entry y) {
                return x.key.compareTo(y.key);
            }
        });
        return b;
    }

    /** Writes the baseline of the entries to the file (creates the parent folder). The command and the server use it. */
    static void write(Path file, List<LintEntry> entries) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Json.writeAtomic(file, of(entries));
    }

    Set<String> keys() {
        Set<String> keys = new LinkedHashSet<String>();
        if (entries != null) for (Entry e : entries) if (e != null && e.key != null) keys.add(e.key);
        return keys;
    }

    /**
     * Reads a baseline file and checks it.
     *
     * @throws IOException when the file has no entries list or an entry has no key
     */
    static LintBaseline readChecked(Path file) throws IOException {
        LintBaseline base = Json.read(file, LintBaseline.class);
        if (base == null || base.entries == null) throw new IOException("no entries list");
        for (Entry be : base.entries) {
            if (be == null || be.key == null) throw new IOException("an entry has no key");
        }
        return base;
    }

    /** The result of a comparison of lint entries with the keys of a baseline. */
    static final class Comparison {
        /** The entries whose baseline key is not in the baseline. */
        final List<LintEntry> newEntries = new ArrayList<LintEntry>();
        int results;
        int inBaseline;
        int newCount;
        int notFound;
    }

    static Comparison compare(List<LintEntry> entries, Set<String> baselineKeys) {
        Comparison c = new Comparison();
        Set<String> current = new HashSet<String>();
        for (LintEntry e : entries) {
            String key = Lint.baselineKey(e);
            current.add(key);
            if (!baselineKeys.contains(key)) c.newEntries.add(e);
        }
        for (String k : current) if (baselineKeys.contains(k)) c.inBaseline++;
        for (String k : baselineKeys) if (!current.contains(k)) c.notFound++;
        c.results = current.size();
        c.newCount = c.results - c.inBaseline;
        return c;
    }
}
