package smoker.cli;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Which build folder a run or a recording uses (WP-14, R-75). */
final class SessionBuild {

    private SessionBuild() {}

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
                throw new IllegalArgumentException(prefix + ": the build is not a folder: " + option);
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
