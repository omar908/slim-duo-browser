package com.squirrelly.slimbrowser.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StartupUpdateChecksTest {
    private val release = ReleaseCheck.Available("0.1.4", 6, "https://github.com/release", "https://github.com/apk", "a".repeat(64))
    private fun prefs() = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("startup-update-test", 0)
        .also { it.edit().clear().commit() }
    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test fun enabledByDefaultAndExactlyOneAttemptPerRollingDayAcrossRestarts() = runBlocking {
        val prefs = prefs(); val clock = AtomicLong(1000); val calls = AtomicInteger(); val scope = scope()
        try {
            fun checker() = StartupUpdateChecks(prefs, scope, clock::get) { calls.incrementAndGet(); ReleaseCheck.Current }
            val first = checker()
            assertTrue(first.enabled)
            first.onStartup(false)!!.join()
            first.onStartup(false)!!.join()
            checker().onStartup(false)!!.join()
            assertEquals(1, calls.get())
            clock.addAndGet(StartupUpdateChecks.DAY_MS - 1)
            checker().onStartup(false)!!.join(); assertEquals(1, calls.get())
            clock.incrementAndGet()
            checker().onStartup(false)!!.join(); assertEquals(2, calls.get())
        } finally { scope.cancel() }
    }

    @Test fun aSlowNetworkNeverBlocksTheCallerAndConcurrentStartsShareOneJob() = runBlocking {
        val scope = scope(); val entered = CompletableDeferred<Unit>(); val finish = CompletableDeferred<Unit>(); val calls = AtomicInteger()
        try {
            val checker = StartupUpdateChecks(prefs(), scope) { calls.incrementAndGet(); entered.complete(Unit); finish.await(); release }
            val job = checker.onStartup(false)!!
            withTimeout(3000) { entered.await() }
            assertFalse(job.isCompleted) // Caller has returned while the request remains suspended.
            repeat(10) { assertSame(job, checker.onStartup(false)) }
            assertEquals(1, calls.get()); assertNull(checker.available.value)
            finish.complete(Unit); job.join()
            assertEquals(release, checker.available.value)
        } finally { scope.cancel() }
    }

    @Test fun privateStartupNeverRequestsOrConsumesTheRegularDailyAttempt() = runBlocking {
        val prefs = prefs(); val scope = scope(); var calls = 0
        try {
            val checker = StartupUpdateChecks(prefs, scope) { calls++; release }
            assertNull(checker.onStartup(true)); assertEquals(0, calls)
            assertFalse(prefs.contains(StartupUpdateChecks.LAST_ATTEMPT))
            checker.onStartup(false)!!.join(); assertEquals(1, calls)
            assertNull(checker.onStartup(true)); assertEquals(1, calls)
        } finally { scope.cancel() }
    }

    @Test fun disablingPersistsPreventsRequestsAndClearsTheNotice() = runBlocking {
        val prefs = prefs(); val scope = scope(); var calls = 0
        try {
            val checker = StartupUpdateChecks(prefs, scope) { calls++; release }
            checker.setEnabled(false); checker.onStartup(false)!!.join(); assertEquals(0, calls)
            assertFalse(StartupUpdateChecks(prefs, scope) { ReleaseCheck.Current }.enabled)
            checker.setEnabled(true); checker.onStartup(false)!!.join()
            assertEquals(release, checker.available.value)
            checker.setEnabled(false); assertNull(checker.available.value)
            checker.setEnabled(true); checker.onStartup(false)!!.join(); assertEquals(1, calls)
        } finally { scope.cancel() }
    }

    @Test fun turningOffDuringARequestPreventsLateNotices() = runBlocking {
        val scope = scope(); val entered = CompletableDeferred<Unit>(); val finish = CompletableDeferred<Unit>()
        try {
            val checker = StartupUpdateChecks(prefs(), scope) { entered.complete(Unit); withContext(NonCancellable) { finish.await() }; release }
            val job = checker.onStartup(false)!!
            withTimeout(3000) { entered.await() }
            checker.setEnabled(false); finish.complete(Unit); job.join()
            assertNull(checker.available.value)
        } finally { scope.cancel() }
    }

    @Test fun failuresAreSilentAndDoNotRetryOnEveryReopen() = runBlocking {
        for (result in listOf(ReleaseCheck.Failed, ReleaseCheck.FeedUnavailable, ReleaseCheck.Current, null)) {
            val scope = scope(); val prefs = prefs(); var calls = 0
            try {
                val checker = StartupUpdateChecks(prefs, scope) {
                    calls++; result ?: throw IOException("Controlled offline failure")
                }
                checker.onStartup(false)!!.join(); checker.onStartup(false)!!.join()
                assertNull(checker.available.value); assertEquals(1, calls)
            } finally { scope.cancel() }
        }
    }

    @Test fun clockRollbackDoesNotSuppressChecksIndefinitely() = runBlocking {
        val prefs = prefs(); val scope = scope(); val clock = AtomicLong(10_000); var calls = 0
        try {
            val checker = StartupUpdateChecks(prefs, scope, clock::get) { calls++; ReleaseCheck.Current }
            checker.onStartup(false)!!.join(); clock.set(1000)
            checker.onStartup(false)!!.join(); assertEquals(2, calls)
            checker.onStartup(false)!!.join(); assertEquals(2, calls)
        } finally { scope.cancel() }
    }

    @Test fun dismissalClearsOnlyTheMatchingNoticeAndDoesNotTriggerAnotherRequest() = runBlocking {
        val prefs = prefs(); val scope = scope(); var calls = 0
        try {
            val checker = StartupUpdateChecks(prefs, scope) { calls++; release }
            checker.onStartup(false)!!.join()
            checker.dismiss(release.copy(versionCode = 99)); assertEquals(release, checker.available.value)
            checker.dismiss(release); assertNull(checker.available.value)
            checker.onStartup(false)!!.join(); assertEquals(1, calls)
        } finally { scope.cancel() }
    }
}
