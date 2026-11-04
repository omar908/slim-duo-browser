package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class BrowserNavigationPolicyTest {
    @Test fun automaticEmbeddedPlayerNavigationIsNeverQueued() {
        assertFalse(BrowserNavigationPolicy.shouldQueue("https://player.example/embed", "https://publisher.example", false, false, true))
    }
    @Test fun automaticTopLevelCrossSiteNavigationUsesItsOwnSetting() {
        assertTrue(BrowserNavigationPolicy.shouldQueue("https://other.example", "https://publisher.example", true, false, true))
        assertFalse(BrowserNavigationPolicy.shouldQueue("https://other.example", "https://publisher.example", true, false, false))
    }
    @Test fun userGesturesAndSameHostAreAllowed() {
        assertFalse(BrowserNavigationPolicy.shouldQueue("https://other.example", "https://publisher.example", true, true, true))
        assertFalse(BrowserNavigationPolicy.shouldQueue("https://publisher.example/next", "https://publisher.example", true, false, true))
    }
    @Test fun searchExemptionsUseHostBoundariesInsteadOfSubstrings() {
        assertFalse(BrowserNavigationPolicy.shouldQueue("https://other.example", "https://www.google.com/search", true, false, true))
        assertTrue(BrowserNavigationPolicy.shouldQueue("https://other.example", "https://google.com.attacker.example", true, false, true))
        assertTrue(BrowserNavigationPolicy.shouldQueue("https://notgoogle.com", "https://publisher.example", true, false, true))
    }
}
