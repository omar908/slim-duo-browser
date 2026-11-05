package com.squirrelly.vbrowser.geckolab;

import org.junit.Test;
import static org.junit.Assert.*;

public class LabNavigationPolicyTest {
    @Test public void noFixtureNavigationBeforePolicyAcknowledgement() {
        assertTrue(LabNavigationPolicy.allowed(false, 12345, "about:blank"));
        assertFalse(LabNavigationPolicy.allowed(false, 12345, "http://localhost:12345/case/basic"));
        assertTrue(LabNavigationPolicy.allowed(true, 12345, "http://localhost:12345/case/basic"));
        assertTrue(LabNavigationPolicy.allowed(true, 12345, "http://127.0.0.1:12345/case/basic"));
    }
    @Test public void onlyTheExactFixtureAuthoritiesAndProtocolAreAllowed() {
        for (String url : new String[]{"http://localhost:54321/", "http://localhost.evil:12345/", "http://127.0.0.1.evil:12345/",
            "https://localhost:12345/", "http://user@localhost:12345/", "file:///secret", "javascript:alert(1)", "not a URI"})
            assertFalse(url, LabNavigationPolicy.allowed(true, 12345, url));
    }
}
