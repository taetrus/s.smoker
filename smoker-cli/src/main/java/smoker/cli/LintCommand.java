package smoker.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static smoker.cli.CommandOptions.req;
import static smoker.cli.CommandOptions.unknownOption;

/** {@code lint}: the lint table, the summary, the baseline and the patch of a run, a scenario folder or a session (WP-09). */
final class LintCommand {

    private LintCommand() {
    }

    private static final java.util.Collection<String> LINT_OPTIONS = Arrays.asList("run", "session", "emit-patch", "baseline", "write-baseline");

    static int run(Map<String, String> o) throws Exception {
        String error = unknownOption(o, "lint", LINT_OPTIONS);
        if (error != null) {
            System.err.println(error);
            return 2;
        }
        SessionFile session = null;
        Path dir;
        Lint.Loaded loaded;
        if (o.containsKey("session")) {
            if (o.containsKey("run")) {
                System.err.println("lint: --session cannot be used with --run");
                return 2;
            }
            try {
                session = SessionFile.read(Paths.get(o.get("session")));
            } catch (java.nio.file.InvalidPathException e) {
                System.err.println("lint: --session is not a path: " + e.getInput().replace('\0', '?') + CodePage.questionMarkHint(e.getInput()));
                return 2;
            } catch (IllegalArgumentException e) {
                System.err.println(e.getMessage());
                return 2;
            }
            dir = session.folder;
            try {
                loaded = Lint.loadSession(session);
            } catch (IOException | java.io.UncheckedIOException e) {
                System.err.println("lint: cannot read " + dir + ": " + e.getMessage());
                return 2;
            }
        } else {
            dir = Paths.get(req(o, "run"));
            try {
                loaded = Files.isDirectory(dir) ? Lint.load(dir) : new Lint.Loaded();
            } catch (IOException | java.io.UncheckedIOException e) {
                System.err.println("lint: cannot read " + dir + ": " + e.getMessage());
                return 2;
            }
        }
        if (loaded.files == 0) {
            System.err.println("lint: no run-result.json and no *.lint.json below " + dir);
            return 2;
        }
        List<smoker.core.model.LintEntry> entries = loaded.entries;
        boolean compare = o.containsKey("baseline");
        if (compare && o.containsKey("write-baseline")) {
            System.err.println("lint: use --baseline or --write-baseline, not both");
            return 2;
        }
        for (String opt : new String[] {"baseline", "write-baseline"}) {
            if (o.containsKey(opt) && "true".equals(o.get(opt))) {   // parse() gives "true" for an option without a value
                if (session != null) {
                    o.put(opt, session.lintBaseline.toString());
                    continue;
                }
                System.err.println("lint: --" + opt + " needs a file. Use lint --run <dir> [--baseline <file> | --write-baseline <file>]");
                return 2;
            }
        }
        Set<String> baselineKeys = null;
        if (compare) {
            String b = o.get("baseline");
            try {
                baselineKeys = LintBaseline.readChecked(Paths.get(b)).keys(); // Paths.get: Windows refuses * ? "
            } catch (Exception e) {
                System.err.println("lint: cannot read the baseline " + b + ": " + e.getMessage());
                return 2;
            }
        }
        int newCount = 0;
        if (compare) {
            LintBaseline.Comparison c = LintBaseline.compare(entries, baselineKeys);
            newCount = c.newCount;
            System.out.print(Lint.table(c.newEntries));
            System.out.println();
            System.out.println(Lint.summary(c.newEntries));
            System.out.println("lint: " + c.results + " result(s), " + c.inBaseline + " in the baseline, " + c.newCount
                    + " new, " + c.notFound + " baseline entries not found");
        } else {
            System.out.print(Lint.table(entries));
            System.out.println();
            System.out.println(Lint.summary(entries));
        }
        if (o.containsKey("write-baseline")) {
            Path b = Paths.get(o.get("write-baseline"));
            try {
                LintBaseline.write(b, entries);
            } catch (IOException e) {
                System.err.println("lint: cannot write " + b + ": " + e.getMessage());
                return 2;
            }
            System.out.println("baseline written to " + b);
        }
        if (o.containsKey("emit-patch")) {
            Path f = Paths.get(o.get("emit-patch"));
            try {
                if (f.toAbsolutePath().getParent() != null) Files.createDirectories(f.toAbsolutePath().getParent());
                Files.write(f, Lint.patch(entries).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (IOException e) {
                System.err.println("lint: cannot write " + f + ": " + e.getMessage());
                return 2;
            }
            System.out.println("patch written to " + f);
        }
        return newCount > 0 ? 1 : 0;
    }
}
