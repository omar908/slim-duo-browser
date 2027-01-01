package com.squirrelly.slimbrowser.network

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit

/** One coordinator per regular application process. Never participates in the navigation gate. */
class StartupUpdateChecks internal constructor(
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val check: suspend () -> ReleaseCheck
) {
    internal constructor(context: Context, client: () -> ReleaseUpdateClient) : this(
        preferences(context), CoroutineScope(SupervisorJob() + Dispatchers.IO),
        check = {
            val installed = context.packageManager.getPackageInfo(context.packageName, 0)
            client().check(PackageInfoCompat.getLongVersionCode(installed), context.packageName)
        }
    )

    private var job: Job? = null
    private val mutableAvailable = MutableStateFlow<ReleaseCheck.Available?>(null)
    internal val available = mutableAvailable.asStateFlow()
    val enabled get() = prefs.getBoolean(ENABLED, true)

    @Synchronized fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(ENABLED, value).apply()
        if (!value) {
            job?.cancel()
            mutableAvailable.value = null
        }
    }

    /** Returns immediately. Recording attempts (including failures) prevents startup retry storms. */
    @Synchronized fun onStartup(incognito: Boolean): Job? {
        if (incognito) return null
        if (job?.isActive == true) return job
        return scope.launch(start = CoroutineStart.LAZY) {
            try {
                ensureActive()
                if (!enabled) return@launch
                val time = now()
                val last = prefs.getLong(LAST_ATTEMPT, 0)
                if (prefs.contains(LAST_ATTEMPT) && time >= last && time - last < DAY_MS) return@launch
                // This runs on the coordinator's IO scope, not on the Activity/UI thread.
                if (!prefs.edit().putLong(LAST_ATTEMPT, time).commit()) return@launch
                ensureActive()
                if (!enabled) return@launch
                val result = check()
                ensureActive()
                if (enabled && result is ReleaseCheck.Available) mutableAvailable.value = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Offline, rate-limited, private feed or malformed metadata: startup stays silent.
            }
        }.also { job = it; it.start() }
    }

    @Synchronized internal fun dismiss(release: ReleaseCheck.Available) {
        if (mutableAvailable.value == release) mutableAvailable.value = null
    }

    companion object {
        const val PREFS = "app_update_checks"
        const val ENABLED = "check_on_startup"
        internal const val LAST_ATTEMPT = "last_startup_attempt"
        internal val DAY_MS = TimeUnit.DAYS.toMillis(1)
        fun preferences(context: Context): SharedPreferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}
