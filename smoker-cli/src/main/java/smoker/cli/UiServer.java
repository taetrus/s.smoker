package smoker.cli;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import smoker.core.io.Json;

import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * The HTTP server of the web UI (WP-10, R-52, spec 7.1). It binds 127.0.0.1 only. It starts no process itself: the API starts the child of a run ({@link UiRuns}).
 * {@link UiGuard} decides first. Then {@code /api/} goes to the API and each other {@code GET} gives a file of the
 * UI below {@code smoker/ui/static/} on the class path, or {@code index.html} when no file matches (client-side
 * routes). A path below {@code /assets/} that is no file gives 404, so a wrong script is never HTML.
 *
 * <p>An event stream (WP-11, R-55) leaves the pool thread after its headers: {@link UiStreams} writes to it.
 *
 * <p>The JDK server reads a request on a thread of the pool and has no time limit for it unless the system
 * property {@code sun.net.httpserver.maxReqTime} is set. A client that sends its request slowly keeps one of the
 * 4 threads. This server sets no limit of its own.
 */
final class UiServer {

    /** The part of the API that the server needs. A test can give a stub. */
    interface Handler {
        UiApi.Response handle(String method, String rawPath, byte[] body);

        /** The server calls this method. {@code rawQuery} is still percent-encoded, or null (WP-12). */
        default UiApi.Response handle(String method, String rawPath, String rawQuery, byte[] body) {
            return handle(method, rawPath, body);
        }

        /** The user theme for the page: {@code system}, {@code dark} or {@code light} (WP-16). */
        default String theme() {
            return "system";
        }
    }

    static final int MAX_BODY = 1024 * 1024;
    static final String STATIC = "smoker/ui/static/";
    private static final String INDEX = "index.html";
    private static final String CSP = "default-src 'self'; frame-ancestors 'none'";

    /** The round of the streams: a recording is read each 100 ms, a run each 500 ms ({@link UiStreams.Source#periodMs}). */
    private static final long STREAM_TICK_MS = 100;
    private static final long STREAM_KEEP_MS = 15000;

    private final UiStreams streams;
    private final Handler handler;
    private final int requestedPort;
    private final String token;
    private final ClassLoader loader;
    private HttpServer server;
    private ExecutorService pool;
    private volatile int port;

    UiServer(final UiApi api, int port, String token) {
        this(new Handler() {
            @Override
            public UiApi.Response handle(String method, String rawPath, byte[] body) {
                return api.handle(method, rawPath, body);
            }

            @Override
            public UiApi.Response handle(String method, String rawPath, String rawQuery, byte[] body) {
                return api.handle(method, rawPath, rawQuery, body);
            }

            @Override
            public String theme() {
                return api.theme();
            }
        }, port, token);
    }

    UiServer(Handler handler, int port, String token) {
        this(handler, port, token, UiServer.class.getClassLoader());
    }

    /** The class loader finds the files of the UI. A test gives one that fails. */
    UiServer(Handler handler, int port, String token, ClassLoader loader) {
        this(handler, port, token, loader, new UiStreams(STREAM_TICK_MS, STREAM_KEEP_MS));
    }

    /** A test gives streams with other times. */
    UiServer(Handler handler, int port, String token, ClassLoader loader, UiStreams streams) {
        this.streams = streams;
        this.handler = handler;
        this.requestedPort = port;
        this.token = token;
        this.loader = loader;
    }

    /** @return the bound port; port 0 selects a free one @throws java.net.BindException when the port is in use */
    int start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), requestedPort), 0);
        port = server.getAddress().getPort();
        pool = Executors.newFixedThreadPool(4, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "smoker-ui-http");
                t.setDaemon(true);
                return t;
            }
        });
        server.setExecutor(pool);
        server.createContext("/", new com.sun.net.httpserver.HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) {
                exchange(exchange);
            }
        });
        server.start();
        return port;
    }

    void stop() {
        streams.close();
        if (server != null) server.stop(0);
        if (pool != null) pool.shutdownNow();
    }

    // ---- one request ---------------------------------------------------------------------------

    private void exchange(HttpExchange x) {
        boolean open = false;
        try {
            UiApi.Response r = answer(x);
            if (r.stream != null) {
                open = openStream(x, r);
            } else {
                send(x, r);
            }
        } catch (IOException e) {
            // The client went away. Nothing to print.
        } catch (Throwable e) {
            e.printStackTrace();
            try {
                send(x, errorResponse(500, "ui: internal error"));
            } catch (IOException | RuntimeException ignored) {
                // The headers were sent already, or the client went away.
            }
        } finally {
            if (!open) x.close();
        }
    }

    /**
     * Sends the headers of an event stream and gives the connection to {@link UiStreams}, which closes it later.
     * The place is checked before the headers, and only this method adds a stream.
     *
     * @return false when the stream is not added; the caller closes the exchange
     */
    private boolean openStream(final HttpExchange x, UiApi.Response r) throws IOException {
        synchronized (streams) {
            if (streams.open() < UiStreams.MAX_OPEN) {
                setHeaders(x, r);
                x.sendResponseHeaders(200, 0); // 0: chunked
                return streams.add(new FilterOutputStream(x.getResponseBody()) {
                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        out.write(b, off, len);
                    }

                    /** Closes the connection too when the last chunk cannot be written. */
                    @Override
                    public void close() {
                        x.close();
                    }
                }, r.stream);
            }
        }
        send(x, errorResponse(503, "ui: too many open streams"));
        return false;
    }

    private UiApi.Response answer(HttpExchange x) throws IOException {
        String method = x.getRequestMethod();
        Headers h = x.getRequestHeaders();
        List<String> hosts = h.get("Host");
        List<String> origins = h.get("Origin");
        boolean single = (hosts == null || hosts.size() <= 1) && (origins == null || origins.size() <= 1);
        if (!single || !UiGuard.permits(method, h.getFirst("Host"), h.getFirst("Origin"), h.getFirst("Content-Type"), port)) {
            return errorResponse(403, "ui: request refused");
        }
        String raw = x.getRequestURI().getRawPath();
        if (raw == null) raw = "/";
        boolean api = raw.equals("/api") || raw.startsWith("/api/");
        if (api && !UiGuard.hasToken(token, method, h.getFirst("X-Smoker-Token"), x.getRequestURI().getRawQuery())) {
            return errorResponse(401, "ui: token needed");
        }
        boolean get = "GET".equals(method);
        boolean known = get || "POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method);
        if (!known || (!get && !api)) return errorResponse(405, "ui: method not allowed");
        if (api) {
            byte[] body = null;
            if ("POST".equals(method) || "PUT".equals(method)) {
                body = readBody(x);
                if (body == null) return errorResponse(413, "ui: request body is larger than " + MAX_BODY + " bytes");
            }
            return handler.handle(method, raw, x.getRequestURI().getRawQuery(), body);
        }
        try {
            return staticFile(x.getRequestURI().getPath());
        } catch (IOException e) {
            // A read error of a UI file is no disconnect: it gives 500 and one stack trace.
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** @return the body, or null when it is larger than the limit. Reads at most one byte more than the limit. */
    private static byte[] readBody(HttpExchange x) throws IOException {
        String length = x.getRequestHeaders().getFirst("Content-Length");
        if (length != null) {
            try {
                if (Long.parseLong(length.trim()) > MAX_BODY) return null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        InputStream in = x.getRequestBody();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf, 0, (int) Math.min(buf.length, MAX_BODY + 1L - out.size()))) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BODY) return null;
        }
        return out.toByteArray();
    }

    // ---- static files --------------------------------------------------------------------------

    private UiApi.Response staticFile(String path) throws IOException {
        boolean asset = path.startsWith("/assets/");
        String name = nameOf(path);
        byte[] bytes = name == null ? null : read(STATIC + name);
        if (bytes != null) return new UiApi.Response(200, contentType(name), INDEX.equals(name) ? withTheme(bytes) : bytes, null);
        if (asset) return errorResponse(404, "ui: not found");
        bytes = read(STATIC + INDEX);
        if (bytes == null) return errorResponse(404, "ui: this jar has no web UI");
        return new UiApi.Response(200, contentType(INDEX), withTheme(bytes), null);
    }

    /** The page of a user theme {@code dark} or {@code light} has {@code data-theme} on {@code <html>} (WP-16, R-67). */
    private byte[] withTheme(byte[] page) {
        String theme = handler.theme();
        if (!theme.equals("dark") && !theme.equals("light")) return page;
        String html = new String(page, StandardCharsets.UTF_8);
        String tag = "<html lang=\"en\">";
        int at = html.indexOf(tag);
        if (at < 0) return page;
        return (html.substring(0, at) + "<html lang=\"en\" data-theme=\"" + theme + "\">"
                + html.substring(at + tag.length())).getBytes(StandardCharsets.UTF_8);
    }

    /** The relative name for a decoded path, or null when it is the root or has a part that is not allowed. */
    private static String nameOf(String path) {
        if (path.equals("/") || !path.startsWith("/")) return null;
        String[] parts = path.substring(1).split("/", -1);
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty() || p.equals(".") || p.equals("..") || p.indexOf('\\') >= 0 || p.indexOf(':') >= 0
                    || p.indexOf('\0') >= 0) {
                return null;
            }
            if (b.length() > 0) b.append('/');
            b.append(p);
        }
        return b.toString();
    }

    /**
     * The bytes of a file on the class path below the UI folder, or null when the name is missing or a folder.
     * A jar file is read through one connection, and the stream closes the jar.
     */
    private byte[] read(String resource) throws IOException {
        URL url = loader.getResource(resource);
        if (url == null) return null;
        try {
            if ("file".equals(url.getProtocol())) {
                java.nio.file.Path p = Paths.get(url.toURI());
                return Files.isRegularFile(p) ? Files.readAllBytes(p) : null;
            }
        } catch (URISyntaxException e) {
            return null;
        }
        URLConnection c = url.openConnection();
        c.setUseCaches(false);
        InputStream in = c.getInputStream();
        try {
            if (c instanceof JarURLConnection && ((JarURLConnection) c).getJarEntry().isDirectory()) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    static String contentType(String name) {
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (ext.equals("html")) return "text/html; charset=utf-8";
        if (ext.equals("js")) return "text/javascript; charset=utf-8";
        if (ext.equals("css")) return "text/css; charset=utf-8";
        if (ext.equals("svg")) return "image/svg+xml; charset=utf-8";
        if (ext.equals("png")) return "image/png";
        if (ext.equals("ico")) return "image/x-icon";
        if (ext.equals("json") || ext.equals("map")) return "application/json; charset=utf-8";
        if (ext.equals("woff2")) return "font/woff2";
        if (ext.equals("txt")) return "text/plain; charset=utf-8";
        return "application/octet-stream";
    }

    // ---- response ------------------------------------------------------------------------------

    private static UiApi.Response errorResponse(int status, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("error", message);
        return new UiApi.Response(status, "application/json; charset=utf-8",
                Json.toString(o).getBytes(StandardCharsets.UTF_8), null);
    }

    private static void setHeaders(HttpExchange x, UiApi.Response r) {
        Headers h = x.getResponseHeaders();
        h.set("Content-Type", r.contentType);
        h.set("X-Content-Type-Options", "nosniff");
        h.set("Referrer-Policy", "no-referrer");
        String path = x.getRequestURI().getPath();
        String raw = x.getRequestURI().getRawPath();
        if (raw != null && (raw.equals("/api") || raw.startsWith("/api/"))) {
            h.set("Cache-Control", "no-store");
        } else if (r.status == 200 && path != null && path.startsWith("/assets/")) {
            h.set("Cache-Control", "max-age=31536000, immutable");
        } else if (r.status == 200) {
            h.set("Cache-Control", "no-cache");
        } else {
            h.set("Cache-Control", "no-store");
        }
        if (r.contentType.startsWith("text/html")) h.set("Content-Security-Policy", CSP);
        if (r.fileName != null) h.set("Content-Disposition", "attachment; filename=\"" + safeName(r.fileName) + "\"");
        if (r.status == 413) h.set("Connection", "close");
    }

    private static void send(HttpExchange x, UiApi.Response r) throws IOException {
        setHeaders(x, r);
        boolean head = "HEAD".equals(x.getRequestMethod());
        byte[] body = r.body == null ? new byte[0] : r.body;
        if (head || body.length == 0) {
            x.sendResponseHeaders(r.status, -1);
            return;
        }
        x.sendResponseHeaders(r.status, body.length);
        OutputStream out = x.getResponseBody();
        out.write(body);
        out.flush();
    }

    /** A file name for the header: printable ASCII only, and no quote or backslash. */
    private static String safeName(String name) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            b.append(c < 0x20 || c > 0x7e || c == '"' || c == '\\' ? '_' : c);
        }
        return b.toString();
    }
}
