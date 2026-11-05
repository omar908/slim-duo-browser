package com.squirrelly.vbrowser.geckolab;

import java.net.URI;

final class LabNavigationPolicy {
    static boolean allowed(boolean ready, int port, String raw) {
        if ("about:blank".equals(raw)) return true;
        if (!ready || raw == null) return false;
        try {
            URI uri = URI.create(raw);
            return "http".equals(uri.getScheme()) && uri.getUserInfo() == null && uri.getPort() == port &&
                ("127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost()));
        } catch (IllegalArgumentException ignored) { return false; }
    }
}
