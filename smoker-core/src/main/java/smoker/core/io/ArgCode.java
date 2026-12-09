package smoker.core.io;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The ASCII form of an argument (F-36). A character that is not plain, and the percent sign,
 * become "%" and two upper-case hex digits of each UTF-8 byte. A plain text without "%" is its own form.
 * The encoded text passes each code page of a command line without a change.
 */
public final class ArgCode {

    /** The first argument of a command line whose other arguments are in the encoded form. */
    public static final String MARK = "--encoded-args";

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private ArgCode() {
    }

    /** True when each character is U+0020 to U+007E. */
    public static boolean plain(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c > 0x7E) {
                return false;
            }
        }
        return true;
    }

    /** Encodes the UTF-8 bytes of the text: a byte 0x20 to 0x7E stays, except "%"; each other byte becomes %XX. */
    public static String encode(String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(bytes.length);
        for (byte b : bytes) {
            int v = b & 0xFF;
            if (v >= 0x20 && v <= 0x7E && v != '%') {
                out.append((char) v);
            } else {
                out.append('%').append(HEX[v >> 4]).append(HEX[v & 0x0F]);
            }
        }
        return out.toString();
    }

    /** Decodes the encoded form. Strict: an IllegalArgumentException for each text that encode cannot give. */
    public static String decode(String s) {
        if (!plain(s)) {
            throw bad(s);
        }
        byte[] bytes = new byte[s.length()];
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '%') {
                bytes[n++] = (byte) c;
                continue;
            }
            if (i + 2 >= s.length()) {
                throw bad(s);
            }
            int hi = hex(s.charAt(i + 1));
            int lo = hex(s.charAt(i + 2));
            if (hi < 0 || lo < 0) {
                throw bad(s);
            }
            bytes[n++] = (byte) (hi << 4 | lo);
            i += 2;
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, n)).toString();
        } catch (CharacterCodingException e) {
            throw bad(s);
        }
    }

    /** Each argument plain: a copy without a change. Else the mark and each argument in the encoded form. */
    public static List<String> encodeArgs(List<String> args) {
        boolean allPlain = true;
        for (String a : args) {
            if (!plain(a)) {
                allPlain = false;
                break;
            }
        }
        List<String> out = new ArrayList<String>(args.size() + 1);
        if (allPlain) {
            out.addAll(args);
            return out;
        }
        out.add(MARK);
        for (String a : args) {
            out.add(encode(a));
        }
        return out;
    }

    /** The first argument is the mark: decodes each other argument. Else the same array. */
    public static String[] decodeArgs(String[] argv) {
        if (argv.length == 0 || !MARK.equals(argv[0])) {
            return argv;
        }
        String[] out = new String[argv.length - 1];
        for (int i = 1; i < argv.length; i++) {
            out[i - 1] = decode(argv[i]);
        }
        return out;
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        return -1;
    }

    private static IllegalArgumentException bad(String s) {
        return new IllegalArgumentException("not in the encoded form: " + s);
    }
}
