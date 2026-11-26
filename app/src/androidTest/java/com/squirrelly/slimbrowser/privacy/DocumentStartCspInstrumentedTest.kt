package com.squirrelly.slimbrowser.privacy

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class DocumentStartCspInstrumentedTest {
    @Test fun offlineMatrixEnforcesDocumentStartWithoutModifyingSavedPolicies() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val context = instrument.targetContext
        val prefs = context.getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, 0)
        val before = prefs.all.toMap()
        val finished = CountDownLatch(1)
        val result = AtomicReference<CspProbeResult>()
        val probe = AtomicReference<DocumentStartCspProbe>()
        var supported = false
        instrument.runOnMainSync {
            supported = DocumentStartCsp.available()
            probe.set(DocumentStartCspProbe(context) { result.set(it); finished.countDown() })
            probe.get().start()
        }
        try {
            assertTrue("Document-start probe timed out", finished.await(35, TimeUnit.SECONDS))
            if (supported) assertTrue(result.get().message, result.get().passed)
            else {
                assertFalse(result.get().passed)
                assertTrue(result.get().message.contains("UNAVAILABLE"))
            }
            assertEquals(before, prefs.all)
            if (supported) assertTrue(result.get().message.contains("7 controlled cases"))
        } finally { instrument.runOnMainSync { probe.get().close(); probe.get().close() } }
    }
    @Test fun cancellationStopsTheProbeAndNeverCompletesAfterDisposal() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        var callback = false
        instrument.runOnMainSync {
            val probe = DocumentStartCspProbe(instrument.targetContext) { callback = true }
            if (DocumentStartCsp.available()) probe.start()
            probe.close(); probe.close()
        }
        instrument.waitForIdleSync()
        assertFalse(callback)
    }
}
