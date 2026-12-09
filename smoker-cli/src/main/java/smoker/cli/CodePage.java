package smoker.cli;

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import smoker.core.proc.Processes;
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

    /** The name of this PC code page for the texts: {@code sun.jnu.encoding} as the system gives it (a test charset gives its own name). */
    static String pcName(Charset cp) {
        String name = testCharset == null ? System.getProperty("sun.jnu.encoding") : null;
        return name != null ? name : cp.name();
    }

    /** Text T-1, or null when {@code cp} carries each character of the absolute path of the agent jar. */
    static String agentJarProblem(String command, Path agentJar, Charset cp, String cpName) {
        String path = agentJar.toAbsolutePath().toString();
        int c = firstNotCarried(path, cp);
        if (c < 0) return null;
        return command + ": the code page " + cpName + " of this PC cannot carry the character U+"
                + Integer.toHexString(c).toUpperCase(Locale.ROOT) + " in the path of the agent jar: " + path
                + ". Put smoker-agent.jar in a folder with an ASCII path.";
    }

    /** {@link #agentJarProblem(String, Path, Charset, String)} for this PC. */
    static String agentJarProblem(String command, Path agentJar) {
        Charset cp = ofThisPc();
        return cp == null ? null : agentJarProblem(command, agentJar, cp, pcName(cp));
    }

    /** Text T-6, or null when {@code <jar>=<argument>} has at most {@value #CALL_LIMIT} bytes in {@code cp}. */
    static String callTooLong(Path agentJar, String argument, Path cfgFile, Charset cp) {
        if (cp == null) return null;
        int n = (agentJar.toAbsolutePath() + "=" + argument).getBytes(cp).length;
        if (n <= CALL_LIMIT) return null;
        return "the call of the agent has " + n + " bytes and the limit is " + CALL_LIMIT
                + ": use a shorter folder path (" + cfgFile.toAbsolutePath() + ")";
    }

    /** Text T-2 for each word that {@code cp} cannot carry. The caller gives the words of the user, never the agent option. */
    static List<String> commandWarnings(String field, List<String> words, Charset cp, String cpName) {
        List<String> lines = new ArrayList<String>();
        for (String w : words) {
            int c = firstNotCarried(w, cp);
            if (c < 0) continue;
            lines.add("warning: " + field + ": the code page " + cpName + " of this PC cannot carry the character U+"
                    + Integer.toHexString(c).toUpperCase(Locale.ROOT) + " in \"" + w + "\". "
                    + "A Java program gets another character in its place. Use workDir and a relative path.");
        }
        return lines;
    }

    /** The T-2 lines for the words of {@code command} (split as the tool starts it), for this PC. */
    static List<String> commandWarnings(String field, String command) {
        List<String> words = new ArrayList<String>();
        for (String w : Processes.split(command)) if (!"{agent}".equals(w)) words.add(w);
        Charset cp = ofThisPc();
        return cp == null ? new ArrayList<String>() : commandWarnings(field, words, cp, pcName(cp));
    }

    /** The two sentences of T-3 with a blank first, or "" when the system is not Windows or {@code text} has no "?". */
    static String questionMarkHint(String text, boolean windows, String cpName) {
        if (!windows || text == null || text.indexOf('?') < 0) return "";
        return " Windows put \"?\" in the place of a character that the code page " + cpName + " cannot carry."
                + " Go to the folder and give a relative path, or use --encoded-args.";
    }

    /** {@link #questionMarkHint(String, boolean, String)} for this system. */
    static String questionMarkHint(String text) {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        return questionMarkHint(text, windows, String.valueOf(System.getProperty("sun.jnu.encoding")));
    }
}
