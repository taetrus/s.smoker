package smoker.cli;

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.file.Path;
import java.util.Locale;

/** The code page of this PC and the texts for a path that it cannot carry (F-36, R-87, spec 7.2 and section 8). */
final class CodePage {

    /** The longest attach argument (bytes in the code page) that JDK 8 and 21 pass whole. */
    static final int CALL_LIMIT = 1000;

    /** For tests: replaces {@link #ofThisPc()} when not null. */
    static Charset testCharset;

    private CodePage() {}

    /** The charset of {@code sun.jnu.encoding}, or null for an unknown name. */
    static Charset ofThisPc() {
        if (testCharset != null) return testCharset;
        try {
            String name = System.getProperty("sun.jnu.encoding");
            return name == null ? null : Charset.forName(name);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The first code point of {@code text} that {@code cp} cannot carry, or -1. A null {@code cp} gives -1. */
    static int firstNotCarried(String text, Charset cp) {
        if (cp == null || text == null) return -1;
        CharsetEncoder enc = cp.newEncoder();
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            if (!enc.canEncode(new String(Character.toChars(c)))) return c;
            i += Character.charCount(c);
        }
        return -1;
    }

    private static String name(Charset cp) {
        return testCharset == null && cp.equals(ofThisPc()) ? System.getProperty("sun.jnu.encoding") : cp.name();
    }

    /** Text T-1, or null when {@code cp} carries each character of the absolute path of the agent jar. */
    static String agentJarProblem(String command, Path agentJar, Charset cp) {
        String path = agentJar.toAbsolutePath().toString();
        int c = firstNotCarried(path, cp);
        if (c < 0) return null;
        return command + ": the code page " + name(cp) + " of this PC cannot carry the character U+"
                + Integer.toHexString(c).toUpperCase(Locale.ROOT) + " in the path of the agent jar: " + path
                + ". Put smoker-agent.jar in a folder with an ASCII path.";
    }

    /** {@link #agentJarProblem(String, Path, Charset)} for this PC. */
    static String agentJarProblem(String command, Path agentJar) {
        return agentJarProblem(command, agentJar, ofThisPc());
    }

    /** Text T-6, or null when {@code <jar>=<argument>} has at most {@value #CALL_LIMIT} bytes in {@code cp}. */
    static String callTooLong(Path agentJar, String argument, Path cfgFile, Charset cp) {
        if (cp == null) return null;
        int n = (agentJar.toAbsolutePath() + "=" + argument).getBytes(cp).length;
        if (n <= CALL_LIMIT) return null;
        return "the call of the agent has " + n + " bytes and the limit is " + CALL_LIMIT
                + ": use a shorter folder path (" + cfgFile.toAbsolutePath() + ")";
    }
}
