package smoker.cli;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

/** The run folders of a session: names and deletion of old folders (WP-10, R-51). */
final class SessionRuns {

    private SessionRuns() {
    }

    /** The UTC time as {@code yyyyMMdd-HHmmss}. When the folder exists, the id gets {@code -2}, {@code -3} and so on. */
    static String newRunId(Path runs, long nowMs) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String base = f.format(new Date(nowMs));
        String id = base;
        for (int n = 2; Files.exists(runs.resolve(id), LinkOption.NOFOLLOW_LINKS); n++) id = base + "-" + n;
        return id;
    }

    /**
     * A folder that is not a link and not another special entry. A Windows junction is a directory and also {@code isOther}
     * (JDK 8 {@code WindowsFileAttributes}: {@code isOther} is true for a reparse point that is not a symbolic link).
     */
    private static boolean isPlainDirectory(Path p) {
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return a.isDirectory() && !a.isOther();
        } catch (IOException e) {
            return false;
        }
    }

    /** The direct subfolders in name sequence. A file, a link and a junction do not count. A missing folder gives an empty list. */
    static List<Path> list(Path runs) {
        List<Path> out = new ArrayList<Path>();
        if (!isPlainDirectory(runs)) return out;
        try (DirectoryStream<Path> s = Files.newDirectoryStream(runs)) {
            for (Path p : s) {
                if (isPlainDirectory(p)) out.add(p);
            }
        } catch (IOException e) {
            return out;
        }
        Collections.sort(out);
        return out;
    }

    private static final Pattern RUN_ID = Pattern.compile("[0-9]{8}-[0-9]{6}(-[0-9]+)?");

    /** True when the name has the form of a run id: {@code yyyyMMdd-HHmmss} with an optional {@code -n}. */
    static boolean isRunId(String name) {
        return RUN_ID.matcher(name).matches();
    }

    /**
     * Deletes the oldest run folders until {@code keepRuns} remain. The folder {@code keepId} stays and counts as one of them.
     * Only a plain folder whose name has the form of a run id is deleted and counted; other folders stay (R17).
     * {@code keepRuns} 0 deletes nothing. A link or a junction inside a folder is removed as an entry; its target stays.
     *
     * @return one text for each delete error
     */
    static List<String> prune(Path runs, int keepRuns, String keepId) {
        List<String> errors = new ArrayList<String>();
        if (keepRuns <= 0) return errors;
        List<Path> all = new ArrayList<Path>();
        for (Path p : list(runs)) if (isRunId(p.getFileName().toString())) all.add(p);
        int remaining = all.size();
        for (Path p : all) {
            if (remaining <= keepRuns) break;
            if (p.getFileName().toString().equals(keepId)) continue;
            try {
                deleteTree(p);
                remaining--;
            } catch (IOException e) {
                errors.add("cannot delete " + p + ": " + e);
            }
        }
        return errors;
    }

    private static void deleteTree(Path root) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) throws IOException {
                if (!a.isOther()) return FileVisitResult.CONTINUE;
                Files.delete(d);
                return FileVisitResult.SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.delete(f);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
