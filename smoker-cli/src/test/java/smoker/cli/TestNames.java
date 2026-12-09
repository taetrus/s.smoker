package smoker.cli;

import org.junit.Assume;

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;

/**
 * A folder name with a blank and non-ASCII characters that a child process can get on a command line. Java on Windows encodes the
 * arguments of a child with {@code sun.jnu.encoding} (an ANSI code page), so a character outside it (for example the Turkish g with breve
 * in Cp1252) turns into {@code ?}. This is a limit of the platform (README, "Folder names").
 */
final class TestNames {

    private TestNames() {}

    /** {@code Çağrı Ö} without the characters that the platform encoding cannot carry. Skips the test when no non-ASCII character is left. */
    static String blankAndNonAscii() {
        String wanted = "Çağrı Ö";
        String enc = System.getProperty("sun.jnu.encoding");
        CharsetEncoder e;
        try {
            e = (enc == null ? Charset.defaultCharset() : Charset.forName(enc)).newEncoder();
        } catch (RuntimeException x) {
            e = Charset.defaultCharset().newEncoder();
        }
        StringBuilder sb = new StringBuilder();
        boolean nonAscii = false;
        for (char c : wanted.toCharArray()) {
            if (e.canEncode(c)) {
                sb.append(c);
                if (c > 127) nonAscii = true;
            }
        }
        Assume.assumeTrue("no non-ASCII character that " + enc + " can carry", nonAscii);
        return sb.toString();
    }
}
