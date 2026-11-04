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
class CspScriptProbeInstrumentedTest {
    @Test fun deviceRunnableProbePassesWithoutChangingSavedPolicies() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, 0)
        val before = prefs.all.toMap()
        val finished = CountDownLatch(1)
        val result = AtomicReference<CspProbeResult>()
        val probe = AtomicReference<CspScriptProbe>()
        instrumentation.runOnMainSync {
            probe.set(CspScriptProbe(context) { result.set(it); finished.countDown() })
            probe.get().start()
        }
        try {
            assertTrue(finished.await(15, TimeUnit.SECONDS))
            assertTrue(result.get().message, result.get().passed)
            assertEquals(before, prefs.all)
        } finally { instrumentation.runOnMainSync { probe.get().close(); probe.get().close() } }
    }
}
