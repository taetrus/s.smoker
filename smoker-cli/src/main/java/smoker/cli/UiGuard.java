package smoker.cli;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * The protection rules 1 and 2 of the web UI server (WP-10, spec 7.1). Each rule is an exact comparison.
 * No HTTP types are used, so a test calls it directly. The server also refuses a request with more than one
 * {@code Host} or {@code Origin} header.
 */
final class UiGuard {

    private UiGuard() {
    }

    /**
     * @param method the HTTP method; only {@code GET} needs no content type and no origin
     * @param host the {@code Host} header, or null
     * @param origin the {@code Origin} header, or null
     * @param contentType the {@code Content-Type} header, or null
     * @param port the port of the server
     */
    static boolean permits(String method, String host, String origin, String contentType, int port) {
        if (!isOwnHost(host, port)) return false;
        if ("GET".equals(method)) return true;
        return isJson(contentType) && isOwnOrigin(origin, port);
    }

    /** @return a new token: 32 lower-case hexadecimal characters from {@link SecureRandom} (rule 6, WP-11, R-57) */
    static String newToken() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder(32);
        for (byte x : b) {
            s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return s.toString();
    }

    /**
     * Rule 6: the request carries the token. The header always counts. The query parameter {@code token} counts for
     * a {@code GET} only, and only when it occurs once. The comparison takes the same time for each wrong value
     * of the same length.
     *
     * @param header the value of {@code X-Smoker-Token}, or null
     * @param rawQuery the raw query of the address, or null
     */
    static boolean hasToken(String expected, String method, String header, String rawQuery) {
        if (same(expected, header)) return true;
        if (!"GET".equals(method) || rawQuery == null) return false;
        String found = null;
        for (String pair : rawQuery.split("&")) {
            if (pair.startsWith("token=")) {
                if (found != null) return false;
                found = pair.substring("token=".length());
            }
        }
        return same(expected, found);
    }

    private static boolean same(String expected, String given) {
        if (given == null || given.isEmpty()) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isOwnHost(String host, int port) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("127.0.0.1:" + port) || h.equals("localhost:" + port);
    }

    private static boolean isOwnOrigin(String origin, int port) {
        if (origin == null) return false;
        String o = origin.toLowerCase(Locale.ROOT);
        return o.equals("http://127.0.0.1:" + port) || o.equals("http://localhost:" + port);
    }

    /** {@code application/json}, with or without parameters, without case. */
    private static boolean isJson(String contentType) {
        if (contentType == null) return false;
        int semicolon = contentType.indexOf(';');
        String type = semicolon < 0 ? contentType : contentType.substring(0, semicolon);
        return "application/json".equals(type.trim().toLowerCase(Locale.ROOT));
    }
}
