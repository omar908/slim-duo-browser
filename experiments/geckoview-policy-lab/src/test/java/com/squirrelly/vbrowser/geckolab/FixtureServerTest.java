package com.squirrelly.vbrowser.geckolab;

import org.junit.Test;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class FixtureServerTest {
    private String request(FixtureServer server, String method, String path, String body, String extraHeaders) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", server.port())) {
            socket.setSoTimeout(5000);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            String head = method + " " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + server.port() + "\r\nContent-Length: " + bytes.length + "\r\n" + extraHeaders + "\r\n";
            socket.getOutputStream().write(head.getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream().write(bytes);
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }
    @Test public void onlyCurrentSuiteFixturesAreServedAndPublisherPoliciesStaySeparate() throws Exception {
        try (FixtureServer server = new FixtureServer()) {
            server.beginSuite(); String old = server.nonce();
            String response = request(server, "GET", "/case/multiple?n=" + old, "", "");
            assertTrue(response.startsWith("HTTP/1.1 200"));
            assertTrue(response.contains("Content-Security-Policy: script-src " + server.trustedOrigin() + "\r\nContent-Security-Policy: script-src 'none'"));
            assertTrue(response.contains("Connection: close"));
            assertTrue(response.contains("Cache-Control: no-store"));
            server.beginSuite();
            assertTrue(request(server, "GET", "/case/basic?n=" + old, "", "").startsWith("HTTP/1.1 404"));
        }
    }
    @Test public void postBodyMustReachTheServerUnchanged() throws Exception {
        try (FixtureServer server = new FixtureServer()) {
            server.beginSuite(); String nonce = server.nonce();
            request(server, "GET", "/post-result?n=" + nonce, "", "");
            assertFalse(server.transportVerified(FixtureServer.Case.POST));
            request(server, "POST", "/post-result?n=" + nonce, "payload=a%26b&nonce=" + nonce, "Content-Type: application/x-www-form-urlencoded\r\n");
            assertTrue(server.transportVerified(FixtureServer.Case.POST));
        }
    }
    @Test public void redirectAndCookiesExposeActualTransportEvidence() throws Exception {
        try (FixtureServer server = new FixtureServer()) {
            server.beginSuite(); String nonce = server.nonce();
            String redirect = request(server, "GET", "/case/redirect?n=" + nonce, "", "");
            assertTrue(redirect.startsWith("HTTP/1.1 302"));
            assertTrue(redirect.contains("Location: " + server.trustedOrigin() + "/redirect-final?n=" + nonce));
            String set = request(server, "GET", "/case/cookies?n=" + nonce, "", "");
            assertTrue(set.contains("Set-Cookie: lab_cookie=" + nonce));
            request(server, "GET", "/cookie-check?n=" + nonce, "", "Cookie: lab_cookie=" + nonce + "\r\n");
            assertTrue(server.transportVerified(FixtureServer.Case.COOKIES));
        }
    }
}
