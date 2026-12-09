package smoker.core.io;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.Test;

public class ArgCodeTest {

    @Test
    public void aNameWithTurkishLettersGoesThereAndBack() {
        String text = "\u00C7a\u011Fr\u0131 \u00D6";
        String encoded = ArgCode.encode(text);
        assertEquals("%C3%87a%C4%9Fr%C4%B1 %C3%96", encoded);
        assertTrue(ArgCode.plain(encoded));
        assertEquals(text, ArgCode.decode(encoded));
    }

    @Test
    public void aPercentSignGoesThereAndBack() {
        String text = "C:\\50% \u00C7a\u011Fr\u0131";
        String encoded = ArgCode.encode(text);
        assertTrue(encoded.contains("%25"));
        assertEquals(text, ArgCode.decode(encoded));
    }

    @Test
    public void aSurrogatePairAndAControlCharacterGoThereAndBack() {
        String text = "a\uD83D\uDE00\tb";
        String encoded = ArgCode.encode(text);
        assertTrue(ArgCode.plain(encoded));
        assertEquals(text, ArgCode.decode(encoded));
    }

    @Test
    public void aPlainTextWithoutPercentIsItsOwnEncodedForm() {
        String text = "C:\\Users\\x y\\.smoker --a=b";
        assertEquals(text, ArgCode.encode(text));
        assertEquals(text, ArgCode.decode(text));
    }

    @Test
    public void decodeRefusesABadText() {
        for (String bad : new String[] {"%", "%4", "%zz", "\u011F", "%C3", "a%"}) {
            try {
                ArgCode.decode(bad);
                fail("no refusal: " + bad);
            } catch (IllegalArgumentException e) {
                assertEquals("not in the encoded form: " + bad, e.getMessage());
            }
        }
    }

    @Test
    public void aPlainListDoesNotChange() {
        List<String> args = Arrays.asList("run", "--session", "C:\\a b\\50%");
        assertEquals(args, ArgCode.encodeArgs(args));
        assertFalse(ArgCode.encodeArgs(args).contains(ArgCode.MARK));
    }

    @Test
    public void aListWithOneOtherCharacterGetsTheMarkAndEachArgumentEncoded() {
        List<String> args = Arrays.asList("run", "--home", "C:\\\u00C7a\u011Fr\u0131", "50%");
        List<String> out = ArgCode.encodeArgs(args);
        assertEquals(ArgCode.MARK, out.get(0));
        assertEquals(5, out.size());
        assertEquals("50%25", out.get(4));
        assertEquals(args, Arrays.asList(ArgCode.decodeArgs(out.toArray(new String[0]))));
    }

    @Test
    public void decodeArgsWithoutTheMarkGivesTheSameArray() {
        String[] argv = {"run", "--x"};
        assertSame(argv, ArgCode.decodeArgs(argv));
        String[] empty = {};
        assertSame(empty, ArgCode.decodeArgs(empty));
        assertArrayEquals(new String[] {}, ArgCode.decodeArgs(new String[] {ArgCode.MARK}));
    }

    @Test
    public void theHexDigitsAreUpperCaseInTheTurkishLocale() {
        Locale old = Locale.getDefault();
        Locale.setDefault(new Locale("tr", "TR"));
        try {
            assertEquals("%C4%B1", ArgCode.encode("\u0131"));
            assertEquals("%C3%AB", ArgCode.encode("\u00EB"));
        } finally {
            Locale.setDefault(old);
        }
    }
}
