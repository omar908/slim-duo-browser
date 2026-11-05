package com.squirrelly.vbrowser.geckolab;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Bounded loopback HTTP fixtures. Never forwards requests or accepts arbitrary page content. */
public final class FixtureServer implements AutoCloseable {
    public enum Case {
        BASIC("basic", "/case/basic", "/case/basic"),
        PUBLISHER("publisher", "/case/publisher", "/case/publisher"),
        MULTIPLE("multiple", "/case/multiple", "/case/multiple"),
        FRAMES("frames", "/case/frames", "/case/frames"),
        POST("post", "/case/post", "/post-result"),
        REDIRECT("redirect", "/case/redirect", "/redirect-final"),
        COOKIES("cookies", "/case/cookies", "/cookie-check");
        public final String id, startPath, finalPath;
        Case(String id, String start, String end) { this.id = id; startPath = start; finalPath = end; }
    }
    private final ServerSocket server;
    private final ExecutorService workers = new ThreadPoolExecutor(2, 4, 5, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(16), runnable -> { Thread t = new Thread(runnable, "lab-http-worker"); t.setDaemon(true); return t; });
    private volatile boolean closed;
    private volatile String nonce = token();
    private volatile boolean postVerified, cookieVerified, redirectVerified;
    private final AtomicInteger untrustedHits = new AtomicInteger();
    private final Map<String, AtomicInteger> trustedHits = new ConcurrentHashMap<>();

    public FixtureServer() throws IOException {
        server = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
        Thread accept = new Thread(() -> {
            while (!closed) try {
                Socket socket = server.accept();
                try { workers.execute(() -> serve(socket)); }
                catch (RejectedExecutionException e) { socket.close(); }
            } catch (IOException e) { if (!closed) close(); }
        }, "lab-http");
        accept.setDaemon(true); accept.start();
    }
    public static String token() { return UUID.randomUUID().toString().replace("-", ""); }
    public int port() { return server.getLocalPort(); }
    public String origin() { return "http://127.0.0.1:" + port(); }
    public String trustedOrigin() { return "http://localhost:" + port(); }
    public String nonce() { return nonce; }
    public void beginSuite() { nonce = token(); postVerified = cookieVerified = redirectVerified = false; untrustedHits.set(0); trustedHits.clear(); }
    public String url(Case c) { return origin() + c.startPath + "?n=" + nonce; }
    public String expectedOrigin(Case c) { return c == Case.REDIRECT ? trustedOrigin() : origin(); }
    public String expectedTitle(Case c) { return (c == Case.PUBLISHER || c == Case.MULTIPLE ? "DENY:" : "PASS:") + nonce + ":" + c.id; }
    public int untrustedHits() { return untrustedHits.get(); }
    public int trustedHits(Case c) { AtomicInteger count = trustedHits.get(c.id); return count == null ? 0 : count.get(); }
    public boolean transportVerified(Case c) {
        return c == Case.POST ? postVerified : c == Case.COOKIES ? cookieVerified : c != Case.REDIRECT || redirectVerified;
    }

    private void serve(Socket socket) {
        try (socket) {
            socket.setSoTimeout(5000);
            InputStream input = socket.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int value, matched = 0;
            byte[] terminator = {'\r', '\n', '\r', '\n'};
            while ((value = input.read()) != -1) {
                head.write(value);
                if (head.size() > 16_384) return;
                matched = value == terminator[matched] ? matched + 1 : (value == '\r' ? 1 : 0);
                if (matched == 4) break;
            }
            String[] lines = new String(head.toByteArray(), StandardCharsets.ISO_8859_1).split("\r\n");
            if (lines.length == 0) return;
            String[] first = lines[0].split(" ");
            if (first.length != 3 || !first[1].startsWith("/")) return;
            Map<String, String> headers = new HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                if (colon > 0) headers.put(lines[i].substring(0, colon).toLowerCase(Locale.ROOT), lines[i].substring(colon + 1).trim());
            }
            int length = Integer.parseInt(headers.getOrDefault("content-length", "0"));
            if (length < 0 || length > 16_384) return;
            byte[] body = new byte[length];
            int offset = 0;
            while (offset < length) { int count = input.read(body, offset, length - offset); if (count < 0) return; offset += count; }
            respond(socket.getOutputStream(), first[0], URI.create(first[1]), headers, new String(body, StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException ignored) { /* malformed fixture requests get no response */ }
    }
    private void respond(OutputStream output, String method, URI uri, Map<String, String> headers, String body) throws IOException {
        Map<String, String> query = new HashMap<>();
        if (uri.getRawQuery() != null) for (String field : uri.getRawQuery().split("&")) {
            String[] pair = field.split("=", 2);
            if (pair.length == 2) query.put(pair[0], pair[1]);
        }
        if (!nonce.equals(query.get("n")) || !(method.equals("GET") || method.equals("POST"))) { send(output, 404, Collections.emptyList(), "text/plain", "Not a fixture"); return; }
        String path = uri.getPath();
        if (path.equals("/untrusted.js")) {
            untrustedHits.incrementAndGet(); send(output, 200, Collections.emptyList(), "application/javascript", "window.untrustedRan=true;"); return;
        }
        if (path.equals("/frame-trusted.js")) {
            String field = "2".equals(query.get("depth")) ? "nestedTrusted" : "frameTrusted";
            send(output, 200, Collections.emptyList(), "application/javascript", "window.top." + field + "=true;"); return;
        }
        if (path.equals("/frame") || path.equals("/nested")) {
            boolean nested = path.equals("/nested");
            String html = "<html><script>window.top.frameInlineRan=true;</script><script src='" + trustedOrigin() + "/frame-trusted.js?n=" + nonce + "&depth=" + (nested ? 2 : 1) + "'></script>" +
                (nested ? "" : "<iframe src='/nested?n=" + nonce + "'></iframe>") + "</html>";
            send(output, 200, Collections.emptyList(), "text/html", html); return;
        }
        if (path.equals("/trusted.js")) {
            Case selected = Arrays.stream(Case.values()).filter(c -> c.id.equals(query.get("case"))).findFirst().orElse(null);
            if (selected == null) { send(output, 404, Collections.emptyList(), "text/plain", "Unknown fixture"); return; }
            trustedHits.computeIfAbsent(selected.id, unused -> new AtomicInteger()).incrementAndGet();
            send(output, 200, Collections.emptyList(), "application/javascript", script(selected)); return;
        }
        Case selected = Arrays.stream(Case.values()).filter(c -> c.startPath.equals(path) || c.finalPath.equals(path)).findFirst().orElse(null);
        if (selected == null) { send(output, 404, Collections.emptyList(), "text/plain", "Unknown fixture"); return; }
        if (path.equals("/case/redirect")) {
            send(output, 302, Arrays.asList("Location: " + trustedOrigin() + "/redirect-final?n=" + nonce,
                "Set-Cookie: hop=" + nonce + "; HttpOnly; SameSite=Lax; Path=/"), "text/html", ""); return;
        }
        if (path.equals("/post-result")) postVerified = method.equals("POST") && body.equals("payload=a%26b&nonce=" + nonce);
        if (path.equals("/cookie-check")) cookieVerified = headers.getOrDefault("cookie", "").contains("lab_cookie=" + nonce);
        if (path.equals("/redirect-final")) redirectVerified = headers.getOrDefault("host", "").equals("localhost:" + port()) && !headers.getOrDefault("cookie", "").contains("hop=");
        List<String> responseHeaders = new ArrayList<>();
        if (selected == Case.PUBLISHER || selected == Case.MULTIPLE) {
            if (selected == Case.MULTIPLE) responseHeaders.add("Content-Security-Policy: script-src " + trustedOrigin());
            responseHeaders.add("Content-Security-Policy: script-src 'none'");
        }
        if (path.equals("/case/cookies")) responseHeaders.add("Set-Cookie: lab_cookie=" + nonce + "; HttpOnly; SameSite=Lax; Path=/");
        String initial = selected == Case.PUBLISHER || selected == Case.MULTIPLE ? expectedTitle(selected) : "WAIT:" + nonce;
        String html = "<html><head><meta charset='utf-8'><title>" + initial + "</title>" +
            "<script>window.inlineRan=true;</script><script src='" + trustedOrigin() + "/trusted.js?n=" + nonce + "&case=" + selected.id + "'></script>" +
            "<script src='" + origin() + "/untrusted.js?n=" + nonce + "'></script></head>" +
            "<body onload='window.handlerRan=true'>" + selected.id +
            (selected == Case.FRAMES ? "<iframe src='/frame?n=" + nonce + "'></iframe>" : "") +
            (path.equals("/case/post") ? "<form id='post' method='post' action='/post-result?n=" + nonce + "'><input name='payload' value='a&amp;b'><input name='nonce' value='" + nonce + "'></form>" : "") + "</body></html>";
        send(output, 200, responseHeaders, "text/html", html);
    }
    private String script(Case c) {
        return "(function(){" +
            (c == Case.POST ? "if(location.pathname==='/case/post'){window.addEventListener('load',()=>document.getElementById('post').submit());return;}" : "") +
            (c == Case.COOKIES ? "if(location.pathname==='/case/cookies'){location.replace('/cookie-check?n=" + nonce + "');return;}" : "") +
            "let evalAllowed=false;try{eval('window.evalRan=true');evalAllowed=true;}catch(e){}" +
            "window.addEventListener('load',()=>setTimeout(()=>{const ok=!window.inlineRan&&!window.handlerRan&&!window.untrustedRan&&!evalAllowed&&" + transportVerified(c) +
            "&&location.origin==='" + expectedOrigin(c) + "'" + (c == Case.FRAMES ? "&&window.frameTrusted&&window.nestedTrusted&&!window.frameInlineRan" : "") +
            ";document.title=(ok?'PASS:':'FAIL:')+'" + nonce + ":" + c.id + "';},200));})();";
    }
    private void send(OutputStream output, int status, List<String> headers, String mime, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + (status == 302 ? " Found" : status == 200 ? " OK" : " Not Found") + "\r\nContent-Type: " + mime + "; charset=utf-8\r\nContent-Length: " + bytes.length +
            "\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n" + String.join("\r\n", headers) + (headers.isEmpty() ? "" : "\r\n") + "\r\n";
        output.write(head.getBytes(StandardCharsets.ISO_8859_1)); output.write(bytes); output.flush();
    }
    @Override public void close() {
        closed = true; try { server.close(); } catch (IOException ignored) { }
        workers.shutdownNow();
    }
}
