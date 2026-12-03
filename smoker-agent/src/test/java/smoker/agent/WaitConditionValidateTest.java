package smoker.agent;

import org.junit.Test;
import smoker.core.model.Action;
import smoker.core.model.Locator;

import java.util.regex.Pattern;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Validation and matching of WAIT_FOR (WP-03, F-02). Needs no display. */
public class WaitConditionValidateTest {

    private static Locator named(String name) {
        Locator l = new Locator();
        l.name = name;
        return l;
    }

    private static void rejects(Action a, String expectedPart) {
        try {
            WaitCondition.validate(a);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedPart));
        }
    }

    @Test
    public void validateAcceptsAGoodAction() {
        Pattern p = WaitCondition.validate(Action.waitFor(named("t.answer"), "text", "ready \\d+", null));
        assertTrue(p.matcher("ready 42").matches());
    }

    @Test
    public void validateRejectsUnknownAttribute() {
        rejects(Action.waitFor(named("x"), "items", "a", null), "text, title, visible, enabled, selected, rowCount, itemCount, selectedIndex");
    }

    @Test
    public void validateRejectsInvalidRegex() {
        rejects(Action.waitFor(named("x"), "text", "(", null), "matches");
    }

    @Test
    public void validateRejectsNullMatches() {
        rejects(Action.waitFor(named("x"), "text", null, null), "matches");
    }

    @Test
    public void validateRejectsMissingLocator() {
        rejects(Action.waitFor(null, "text", "a", null), "locator");
    }

    @Test
    public void matchesNeedsTheWholeValue() {
        assertFalse(WaitCondition.matches(Pattern.compile("ready"), "ready 42"));
        assertTrue(WaitCondition.matches(Pattern.compile("ready \\d+"), "ready 42"));
        assertFalse(WaitCondition.matches(Pattern.compile(".*"), null));
        assertFalse(WaitCondition.matches(Pattern.compile(".*"), WaitCondition.NOT_FOUND));
    }

    /**
     * The default of the page for a shortened value (I-1 follow-up): the literal regex of the prefix without the mark,
     * then {@code [\s\S]*}. It must fully match the real longer value, as the replay checks it.
     */
    @Test
    public void theDefaultOfAShortenedValueMatchesTheFullValue() {
        StringBuilder b = new StringBuilder();
        while (b.length() < 5000) b.append("line (1) a.b * $x\n");
        String full = b.toString();
        String sent = RecorderControl.shorten(full);
        assertTrue(sent.endsWith("\u2026"));
        String prefix = sent.substring(0, sent.length() - 1);
        String matches = RecorderToolbar.literalRegex(prefix) + "[\\s\\S]*";
        Pattern p = WaitCondition.validate(Action.waitFor(named("t.log"), "text", matches, null));
        assertTrue(WaitCondition.matches(p, full));
        assertFalse(WaitCondition.matches(p, "other" + full));
        assertFalse("the literal regex of the shortened value alone does not match",
                WaitCondition.matches(Pattern.compile(RecorderToolbar.literalRegex(sent)), full));
    }

    /** The shortening does not cut a surrogate pair: no lone high surrogate before the mark. */
    @Test
    public void shortenKeepsASurrogatePairWhole() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < RecorderControl.MAX_TEXT - 1; i++) b.append('a');
        b.append("\uD83D\uDE00");   // the pair takes the places MAX_TEXT - 1 and MAX_TEXT
        b.append("tail");
        String s = RecorderControl.shorten(b.toString());
        assertTrue(s.endsWith("\u2026"));
        char last = s.charAt(s.length() - 2);
        assertFalse("a lone high surrogate", Character.isHighSurrogate(last));
        assertTrue(s.length() <= RecorderControl.MAX_TEXT + 1);
    }
}
