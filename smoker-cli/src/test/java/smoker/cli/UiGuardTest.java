package smoker.cli;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The protection rules 1 and 2 (WP-10, spec 7.1). */
public class UiGuardTest {

    private static final String JSON = "application/json";

    @Test
    public void hostMustBeLoopbackWithThePort() {
        assertTrue(UiGuard.permits("GET", "127.0.0.1:8765", null, null, 8765));
        assertTrue(UiGuard.permits("GET", "localhost:8765", null, null, 8765));
        assertTrue(UiGuard.permits("GET", "LocalHost:8765", null, null, 8765));
        assertFalse(UiGuard.permits("GET", "example.org", null, null, 8765));
        assertFalse(UiGuard.permits("GET", "example.org:8765", null, null, 8765));
        assertFalse(UiGuard.permits("GET", "127.0.0.1:9999", null, null, 8765));
        assertFalse(UiGuard.permits("GET", "127.0.0.1", null, null, 8765));
        assertFalse(UiGuard.permits("GET", null, null, null, 8765));
        assertFalse(UiGuard.permits("GET", "127.0.0.1.example.org:8765", null, null, 8765));
        assertFalse(UiGuard.permits("GET", "127.0.0.1:8765, example.org", null, null, 8765));
    }

    @Test
    public void getNeedsNoOrigin() {
        assertTrue(UiGuard.permits("GET", "127.0.0.1:8765", null, null, 8765));
        assertTrue(UiGuard.permits("GET", "127.0.0.1:8765", "http://example.org", "text/plain", 8765));
    }

    @Test
    public void postNeedsJsonAndTheOwnOrigin() {
        for (String m : new String[] {"POST", "PUT", "DELETE", "HEAD", "PATCH"}) {
            assertTrue(m, UiGuard.permits(m, "127.0.0.1:8765", "http://127.0.0.1:8765", JSON, 8765));
            assertTrue(m, UiGuard.permits(m, "localhost:8765", "http://localhost:8765", "application/json; charset=utf-8", 8765));
            assertTrue(m, UiGuard.permits(m, "127.0.0.1:8765", "http://localhost:8765", "Application/JSON", 8765));
            assertFalse(m, UiGuard.permits(m, "127.0.0.1:8765", null, JSON, 8765));
            assertFalse(m, UiGuard.permits(m, "127.0.0.1:8765", "http://example.org", JSON, 8765));
            assertFalse(m, UiGuard.permits(m, "127.0.0.1:8765", "https://127.0.0.1:8765", JSON, 8765));
            assertFalse(m, UiGuard.permits(m, "127.0.0.1:8765", "http://127.0.0.1:9999", JSON, 8765));
            assertFalse(m, UiGuard.permits(m, "127.0.0.1:8765", "http://127.0.0.1:8765", "text/plain", 8765));
            assertFalse(m, UiGuard.permits(m, "127.0.0.1:8765", "http://127.0.0.1:8765", null, 8765));
            assertFalse(m, UiGuard.permits(m, "127.0.0.1:8765", "http://127.0.0.1:8765", "application/jsonx", 8765));
        }
    }

    @Test
    public void aWrongHostFailsAlsoWithAGoodOrigin() {
        assertFalse(UiGuard.permits("POST", "example.org", "http://127.0.0.1:8765", JSON, 8765));
    }

    @Test
    public void newTokenHas32HexCharactersAndChanges() {
        String a = UiGuard.newToken();
        String b = UiGuard.newToken();
        assertTrue(a, a.matches("[0-9a-f]{32}"));
        assertTrue(b, b.matches("[0-9a-f]{32}"));
        assertFalse(a.equals(b));
    }

    @Test
    public void theHeaderGivesAccess() {
        String t = UiGuard.newToken();
        assertTrue(UiGuard.hasToken(t, "GET", t, null));
        assertTrue(UiGuard.hasToken(t, "POST", t, null));
        assertTrue(UiGuard.hasToken(t, "DELETE", t, "a=1"));
    }

    @Test
    public void theQueryGivesAccessToAGetOnly() {
        String t = UiGuard.newToken();
        assertTrue(UiGuard.hasToken(t, "GET", null, "a=1&token=" + t));
        assertTrue(UiGuard.hasToken(t, "GET", null, "token=" + t));
        assertFalse(UiGuard.hasToken(t, "POST", null, "a=1&token=" + t));
        assertFalse(UiGuard.hasToken(t, "DELETE", null, "token=" + t));
    }

    @Test
    public void aWrongOrMissingTokenIsRefused() {
        String t = UiGuard.newToken();
        String wrong = (t.charAt(0) == 'a' ? "b" : "a") + t.substring(1);
        assertFalse(UiGuard.hasToken(t, "GET", null, null));
        assertFalse(UiGuard.hasToken(t, "GET", "", null));
        assertFalse(UiGuard.hasToken(t, "GET", null, ""));
        assertFalse(UiGuard.hasToken(t, "GET", wrong, null));
        assertFalse(UiGuard.hasToken(t, "GET", null, "token=" + wrong));
        assertFalse(UiGuard.hasToken(t, "GET", null, "token="));
        assertFalse(UiGuard.hasToken(t, "GET", null, "token=" + t + "&token=" + t));
        assertFalse(UiGuard.hasToken(t, "GET", t.substring(1), null));
    }
}
