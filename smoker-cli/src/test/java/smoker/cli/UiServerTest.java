package smoker.cli;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** The server of the web UI with real sockets (WP-10, R-52, spec 7.1). */
public class UiServerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String TOKEN = "0123456789abcdef0123456789abcdef";

    private UiServer server;
    private int port;
    /** The helper {@code request} sends the token header, unless a test sets this to false. */
    private boolean sendToken = true;

    private static final class Reply {
        int status;
        final Map<String, String> headers = new LinkedHashMap<String, String>();
        byte[] body = new byte[0];

        String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }

        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    @Before
    public void startServer() throws Exception {
        SessionList sessions = new SessionList(tmp.newFolder("home").toPath());
        UiApi api = new UiApi(sessions, tmp.getRoot().toPath().resolve("cli.jar"), null, new UiRuns(sessions, null, UiRunsTest.REFUSE));
        server = new UiServer(api, 0, TOKEN);
        port = server.start();
    }

    @After
    public void stopServer() {
        if (server != null) server.stop();
    }

    /** Writes in a second thread: a server that answers 413 early may close before it read the whole body. */
    private Reply send(final byte[] request) throws Exception {
        return send(request, false);
    }

    private Reply send(final byte[] request, final boolean halfClose) throws Exception {
        final Socket s = new Socket("127.0.0.1", port);
        try {
            s.setSoTimeout(10000);
            Thread writer = new Thread(new Runnable() {
                public void run() {
                    try {
                        OutputStream out = s.getOutputStream();
                        out.write(request);
                        out.flush();
                        if (halfClose) s.shutdownOutput();
                    } catch (IOException e) {
                        // The server closed early.
                    }
                }
            });
            writer.start();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) all.write(buf, 0, n);
            writer.join();
            return parse(all.toByteArray());
        } finally {
            s.close();
        }
    }

    private static Reply parse(byte[] all) {
        String head = new String(all, StandardCharsets.ISO_8859_1);
        int end = head.indexOf("\r\n\r\n");
        assertTrue(head, end > 0);
        String[] lines = head.substring(0, end).split("\r\n");
        Reply r = new Reply();
        r.status = Integer.parseInt(lines[0].split(" ")[1]);
        for (int i = 1; i < lines.length; i++) {
            int c = lines[i].indexOf(':');
            r.headers.put(lines[i].substring(0, c).toLowerCase(Locale.ROOT), lines[i].substring(c + 1).trim());
        }
        byte[] body = new byte[all.length - end - 4];
        System.arraycopy(all, end + 4, body, 0, body.length);
        if ("chunked".equals(r.headers.get("transfer-encoding"))) body = unchunk(body);
        r.body = body;
        return r;
    }

    private static byte[] unchunk(byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = 0;
        while (i < b.length) {
            int e = i;
            while (b[e] != '\r') e++;
            int size = Integer.parseInt(new String(b, i, e - i, StandardCharsets.ISO_8859_1).trim(), 16);
            if (size == 0) break;
            out.write(b, e + 2, size);
            i = e + 2 + size + 2;
        }
        return out.toByteArray();
    }

    private Reply request(String method, String path, String... headers) throws Exception {
        return request(method, path, null, headers);
    }

    private Reply request(String method, String path, byte[] body, String... headers) throws Exception {
        StringBuilder b = new StringBuilder(method + " " + path + " HTTP/1.1\r\n");
        boolean host = false;
        for (String h : headers) {
            b.append(h).append("\r\n");
            host |= h.toLowerCase(Locale.ROOT).startsWith("host:");
        }
        if (!host) b.append("Host: 127.0.0.1:").append(port).append("\r\n");
        if (sendToken) b.append("X-Smoker-Token: ").append(TOKEN).append("\r\n");
        if (body != null) b.append("Content-Length: ").append(body.length).append("\r\n");
        b.append("Connection: close\r\n\r\n");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(b.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (body != null) out.write(body);
        return send(out.toByteArray());
    }

    private String[] json() {
        return new String[] {"Content-Type: application/json", "Origin: http://127.0.0.1:" + port};
    }

    @Test
    public void anApiRequestWithoutTheTokenGets401() throws Exception {
        sendToken = false;
        for (String path : new String[] {"/api", "/api/", "/api/v1/sessions"}) {
            Reply r = request("GET", path);
            assertEquals(path, 401, r.status);
            assertTrue(r.text(), r.text().replaceAll("\\s", "").equals("{\"error\":\"ui:tokenneeded\"}"));
        }
        assertEquals(401, request("POST", "/api/v1/sessions", "{}".getBytes(StandardCharsets.UTF_8), json()).status);
        assertEquals(401, request("GET", "/api/v1/sessions", "X-Smoker-Token: wrong").status);
        assertEquals(200, request("GET", "/api/v1/sessions?token=" + TOKEN).status);
        assertEquals(200, request("GET", "/api/v1/sessions", "X-Smoker-Token: " + TOKEN).status);
    }

    @Test
    public void aStaticFileNeedsNoToken() throws Exception {
        sendToken = false;
        assertEquals(200, request("GET", "/").status);
    }

    @Test
    public void aWrongHostStillGets403BeforeTheTokenRule() throws Exception {
        sendToken = false;
        assertEquals(403, request("GET", "/api/v1/sessions", "Host: example.org").status);
    }

    @Test
    public void eachResponseHasNoReferrer() throws Exception {
        assertEquals("no-referrer", request("GET", "/api/v1/sessions").header("Referrer-Policy"));
        assertEquals("no-referrer", request("GET", "/").header("Referrer-Policy"));
        Reply refused = request("GET", "/api/v1/sessions", "Host: example.org");
        assertEquals(403, refused.status);
        assertEquals("no-referrer", refused.header("Referrer-Policy"));
        sendToken = false;
        assertEquals("no-referrer", request("GET", "/api/v1/sessions").header("Referrer-Policy"));
    }

    @Test
    public void apiHasTheSecurityHeaders() throws Exception {
        Reply r = request("GET", "/api/v1/sessions");
        assertEquals(r.text(), 200, r.status);
        assertEquals("nosniff", r.header("X-Content-Type-Options"));
        assertEquals("no-store", r.header("Cache-Control"));
        assertTrue(r.header("Content-Type"), r.header("Content-Type").startsWith("application/json"));
    }

    @Test
    public void rootGivesIndexHtml() throws Exception {
        Reply r = request("GET", "/");
        assertEquals(200, r.status);
        assertEquals("text/html; charset=utf-8", r.header("Content-Type"));
        assertTrue(r.text(), r.text().contains("<div id=\"root\">"));
        assertEquals("no-cache", r.header("Cache-Control"));
        assertEquals("nosniff", r.header("X-Content-Type-Options"));
        assertEquals("default-src 'self'; frame-ancestors 'none'", r.header("Content-Security-Policy"));
    }

    @Test
    public void indexHtmlHasNoInlineScriptOrStyleThatThePolicyBlocks() throws Exception {
        String html = request("GET", "/").text().toLowerCase(Locale.ROOT);
        assertFalse(html, html.matches("(?s).*<script(?![^>]*\\ssrc=)[^>]*>.*"));
        assertFalse(html, html.contains("<style"));
        assertFalse(html, html.contains(" style="));
        assertFalse(html, html.matches("(?s).*\\son[a-z]+=.*"));
    }

    @Test
    public void unknownPathGivesIndexHtmlWithStatus200() throws Exception {
        Reply r = request("GET", "/sessions/x/runs");
        assertEquals(200, r.status);
        assertTrue(r.text(), r.text().contains("<div id=\"root\">"));
        assertEquals("no-cache", r.header("Cache-Control"));
    }

    private String firstAsset() throws Exception {
        Matcher m = Pattern.compile("src=\"(/assets/[^\"]+\\.js)\"").matcher(request("GET", "/").text());
        assertTrue(m.find());
        return m.group(1);
    }

    @Test
    public void assetIsServedWithItsType() throws Exception {
        Reply r = request("GET", firstAsset());
        assertEquals(200, r.status);
        assertTrue(r.header("Content-Type"), r.header("Content-Type").startsWith("text/javascript"));
        assertTrue(r.header("Content-Type"), r.header("Content-Type").contains("charset=utf-8"));
        assertEquals("max-age=31536000, immutable", r.header("Cache-Control"));
        assertEquals("nosniff", r.header("X-Content-Type-Options"));
        assertTrue(r.body.length > 100);
    }

    @Test
    public void missingAssetGives404NotHtml() throws Exception {
        for (String p : new String[] {"/assets/nothing.js", "/assets/", "/assets/../index.html", "/assets/a%2fb.js"}) {
            Reply r = request("GET", p);
            assertEquals(p, 404, r.status);
            assertFalse(p, r.header("Content-Type").startsWith("text/html"));
        }
        assertEquals(200, request("GET", "/assets").status);
    }

    @Test
    public void wrongHostIs403() throws Exception {
        Reply r = request("GET", "/api/v1/sessions", "Host: example.org");
        assertEquals(403, r.status);
        assertEquals("nosniff", r.header("X-Content-Type-Options"));
        r = request("GET", "/", "Host: 127.0.0.1:1");
        assertEquals(403, r.status);
    }

    @Test
    public void moreThanOneHostOrOriginHeaderIs403() throws Exception {
        // The JDK server may refuse a duplicate Host header itself with 400. Either way the request is refused.
        Reply r = request("GET", "/", "Host: 127.0.0.1:" + port, "Host: localhost:" + port);
        assertTrue(String.valueOf(r.status), r.status == 403 || r.status == 400);
        r = request("GET", "/", "Origin: http://127.0.0.1:" + port, "Origin: http://127.0.0.1:" + port);
        assertEquals(403, r.status);
    }

    @Test
    public void postWithoutOriginIs403() throws Exception {
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        assertEquals(403, request("POST", "/api/v1/sessions", body, "Content-Type: application/json").status);
        assertEquals(403, request("POST", "/api/v1/sessions", body, "Origin: http://example.org",
                "Content-Type: application/json").status);
        assertEquals(403, request("POST", "/api/v1/sessions", body, "Origin: http://127.0.0.1:" + port,
                "Content-Type: text/plain").status);
    }

    @Test
    public void postWithTheOwnOriginReachesTheApi() throws Exception {
        Reply r = request("POST", "/api/v1/sessions", "{}".getBytes(StandardCharsets.UTF_8), json());
        assertEquals(r.text(), 400, r.status);
        assertTrue(r.text(), r.text().contains("\"error\""));
    }

    @Test
    public void getWithAForeignOriginIsPermittedAndHasNoCorsHeader() throws Exception {
        Reply r = request("GET", "/api/v1/sessions", "Origin: http://example.org");
        assertEquals(200, r.status);
        for (String h : r.headers.keySet()) assertFalse(h, h.startsWith("access-control-"));
    }

    @Test
    public void staticPathCannotLeaveTheFolder() throws Exception {
        String[] paths = {"/..%2f..%2fMETA-INF/MANIFEST.MF", "/%2e%2e/%2e%2e/META-INF/MANIFEST.MF",
                "/META-INF/MANIFEST.MF", "/smoker/cli/Main.class", "/a%5cb", "/a%3ab", "/a%00b", "//index.html",
                "/..%5c..%5cMETA-INF", "/smoker/ui/static/index.html"};
        for (String p : paths) {
            Reply r = request("GET", p);
            if (r.status == 200) {
                assertTrue(p + " " + r.text(), r.text().contains("<div id=\"root\">"));
            } else {
                // 400 is the answer of the JDK server to a request line that is not a valid URI path.
                assertTrue(p + " " + r.status, r.status == 404 || r.status == 400);
            }
            assertFalse(p, r.text().contains("Manifest-Version"));
        }
    }

    @Test
    public void headIsAnswered() throws Exception {
        Reply r = request("HEAD", "/");
        assertEquals(403, r.status);
        assertEquals(0, r.body.length);
        r = request("HEAD", "/api/v1/sessions", json());
        assertEquals(405, r.status);
        assertEquals(0, r.body.length);
        r = request("HEAD", "/", "Host: example.org");
        assertEquals(403, r.status);
        assertEquals(0, r.body.length);
    }

    @Test
    public void aMethodThatIsNotKnownIs405WithTheApiErrorBody() throws Exception {
        Reply r = request("PATCH", "/api/v1/sessions", "{}".getBytes(StandardCharsets.UTF_8), json());
        assertEquals(405, r.status);
        assertTrue(r.text(), r.text().contains("\"error\""));
        r = request("POST", "/sessions", "{}".getBytes(StandardCharsets.UTF_8), json());
        assertEquals(405, r.status);
        assertTrue(r.text(), r.text().contains("\"error\""));
        r = request("DELETE", "/index.html", json());
        assertEquals(405, r.status);
    }

    @Test
    public void apiOutsideV1Gives404Json() throws Exception {
        for (String p : new String[] {"/api", "/api/", "/api/v2/sessions", "/api/index.html", "/api/v1"}) {
            Reply r = request("GET", p);
            assertEquals(p, 404, r.status);
            assertTrue(p + r.header("Content-Type"), r.header("Content-Type").startsWith("application/json"));
            assertEquals("no-store", r.header("Cache-Control"));
        }
    }

    /**
     * The header says more than the limit, and the client sends no body: the server answers 413 without a read.
     * A client that sends the whole body can see a closed connection instead of the 413, because the server closes
     * the connection with unread data. This test avoids that race.
     */
    @Test
    public void aDeclaredLengthOverOneMegabyteGives413WithoutReadingTheBody() throws Exception {
        String raw = "POST /api/v1/sessions HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-Smoker-Token: " + TOKEN + "\r\nContent-Type: application/json\r\n"
                + "Origin: http://127.0.0.1:" + port + "\r\nContent-Length: " + (UiServer.MAX_BODY + 1)
                + "\r\n\r\n";
        Reply r = send(raw.getBytes(StandardCharsets.ISO_8859_1), true);
        assertEquals(413, r.status);
        assertTrue(r.text(), r.text().contains("\"error\""));
    }

    @Test
    public void aBodyOfExactlyOneMegabyteIsRead() throws Exception {
        byte[] max = new byte[1024 * 1024];
        java.util.Arrays.fill(max, (byte) ' ');
        Reply r = request("POST", "/api/v1/sessions", max, json());
        assertNotEquals(413, r.status);
    }

    @Test
    public void aChunkedBodyOverTheLimitGives413() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(("POST /api/v1/sessions HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-Smoker-Token: " + TOKEN + "\r\nContent-Type: application/json\r\n"
                + "Origin: http://127.0.0.1:" + port + "\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        byte[] chunk = new byte[64 * 1024];
        java.util.Arrays.fill(chunk, (byte) ' ');
        // 16 chunks of 64 KB are the limit, and one more byte is over it. The excess is small, because the JDK
        // drains up to 64 KB of an unread body at close, and a larger excess could end in a reset.
        for (int i = 0; i < 16; i++) {
            out.write((Integer.toHexString(chunk.length) + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.write(chunk);
            out.write("\r\n".getBytes(StandardCharsets.ISO_8859_1));
        }
        out.write("1\r\n \r\n".getBytes(StandardCharsets.ISO_8859_1));
        out.write("0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
        Reply r = send(out.toByteArray());
        assertEquals(413, r.status);
    }

    // ---- with a stub handler -------------------------------------------------------------------

    private void restartWith(UiServer.Handler h) throws Exception {
        server.stop();
        server = new UiServer(h, 0, TOKEN);
        port = server.start();
    }

    @Test
    public void aDownloadGetsContentDisposition() throws Exception {
        restartWith(new UiServer.Handler() {
            public UiApi.Response handle(String m, String p, byte[] b) {
                return new UiApi.Response(200, "text/plain; charset=utf-8", "x".getBytes(StandardCharsets.UTF_8),
                        "a\"b\r\nc.txt");
            }
        });
        Reply r = request("GET", "/api/v1/x");
        assertEquals(200, r.status);
        assertEquals("attachment; filename=\"a_b__c.txt\"", r.header("Content-Disposition"));
        assertEquals("x", r.text());
    }

    @Test
    public void anExceptionInTheHandlerGives500AndTheServerGoesOn() throws Exception {
        restartWith(new UiServer.Handler() {
            public UiApi.Response handle(String m, String p, byte[] b) {
                if (p.endsWith("boom")) throw new IllegalStateException("boom");
                return new UiApi.Response(200, "text/plain", new byte[0], null);
            }
        });
        java.io.PrintStream old = System.err;
        System.setErr(new java.io.PrintStream(new ByteArrayOutputStream()));
        try {
            Reply r = request("GET", "/api/v1/boom");
            assertEquals(500, r.status);
            assertTrue(r.text(), r.text().contains("\"error\""));
        } finally {
            System.setErr(old);
        }
        assertEquals(200, request("GET", "/api/v1/ok").status);
    }

    /**
     * The client aborts AFTER the handler was called and BEFORE the server sends. The order is fixed with two latches:
     * a reset right after the request can drop a request that the server has not read yet (seen on Windows).
     */
    @Test
    public void aClientThatDisconnectsPrintsNoStackTrace() throws Exception {
        final java.util.concurrent.CountDownLatch handled = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch aborted = new java.util.concurrent.CountDownLatch(1);
        restartWith(new UiServer.Handler() {
            public UiApi.Response handle(String m, String p, byte[] b) {
                handled.countDown();
                try {
                    // Wait until the client has closed; the send then meets a closed connection.
                    aborted.await(10, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new UiApi.Response(200, "text/plain", new byte[4 * 1024 * 1024], null);
            }
        });
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        java.io.PrintStream old = System.err;
        System.setErr(new java.io.PrintStream(err));
        try {
            Socket s = new Socket("127.0.0.1", port);
            try {
                s.setSoLinger(true, 0);
                s.getOutputStream().write(("GET /api/v1/big HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-Smoker-Token: " + TOKEN + "\r\n\r\n")
                        .getBytes(StandardCharsets.ISO_8859_1));
                s.getOutputStream().flush();
                assertTrue("the handler was not called", handled.await(10, java.util.concurrent.TimeUnit.SECONDS));
                s.close();
            } finally {
                aborted.countDown();
            }
            Thread.sleep(200); // the send of the aborted exchange follows the handler; a negative has no signal
            assertEquals(200, request("GET", "/api/v1/ok").status);
        } finally {
            System.setErr(old);
        }
        assertEquals(err.toString(), "", err.toString());
    }

    /** A class loader whose UI files cannot be read, as after the CLI jar was replaced while the server ran. */
    private static final class BrokenLoader extends ClassLoader {
        BrokenLoader() {
            super(UiServerTest.class.getClassLoader());
        }

        @Override
        public java.net.URL getResource(String name) {
            if (!name.startsWith(UiServer.STATIC)) return super.getResource(name);
            try {
                return new java.net.URL("broken", null, -1, "/" + name, new java.net.URLStreamHandler() {
                    @Override
                    protected java.net.URLConnection openConnection(java.net.URL u) {
                        return new java.net.URLConnection(u) {
                            @Override
                            public void connect() throws IOException {
                                throw new IOException("truncated jar");
                            }

                            @Override
                            public InputStream getInputStream() throws IOException {
                                throw new IOException("truncated jar");
                            }
                        };
                    }
                });
            } catch (java.net.MalformedURLException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Test
    public void aReadErrorOfAStaticFileGives500AndOneStackTrace() throws Exception {
        server.stop();
        server = new UiServer(new UiServer.Handler() {
            public UiApi.Response handle(String m, String p, byte[] b) {
                return new UiApi.Response(200, "text/plain", new byte[0], null);
            }
        }, 0, TOKEN, new BrokenLoader());
        port = server.start();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        java.io.PrintStream old = System.err;
        System.setErr(new java.io.PrintStream(err));
        Reply r;
        try {
            r = request("GET", "/");
        } finally {
            System.setErr(old);
        }
        assertEquals(500, r.status);
        assertTrue(r.text(), r.text().contains("\"error\""));
        assertTrue(err.toString(), err.toString().contains("truncated jar"));
        assertEquals(err.toString(), 1, err.toString().split("java.io.UncheckedIOException", -1).length - 1);
    }

    @Test
    public void aPortInUseGivesABindException() throws Exception {
        UiServer second = new UiServer(new UiServer.Handler() {
            public UiApi.Response handle(String m, String p, byte[] b) {
                return null;
            }
        }, port, TOKEN);
        try {
            second.start();
            org.junit.Assert.fail("no BindException");
        } catch (java.net.BindException expected) {
            assertNotNull(expected);
        }
    }

    @Test
    public void theRunPathsNeedTheTokenAndTheOwnOriginForPost() throws Exception {
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        for (String path : new String[] {"/api/v1/sessions/x/runs", "/api/v1/sessions/x/runs/20240101-000000/stop"}) {
            sendToken = false;
            assertEquals(path, 401, request("POST", path, body, json()).status);
            sendToken = true;
            assertEquals(path, 403, request("POST", path, body, "Origin: http://example.org",
                    "Content-Type: application/json").status);
            assertEquals(path, 403, request("POST", path, body, "Content-Type: application/json").status);
            assertEquals(path, 403, request("POST", path, body, "Origin: http://127.0.0.1:" + port,
                    "Content-Type: text/plain").status);
        }
    }
}
