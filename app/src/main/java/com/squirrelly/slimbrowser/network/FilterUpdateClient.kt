package com.squirrelly.slimbrowser.network

import android.content.*
import android.os.*
import com.squirrelly.slimbrowser.privacy.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Activity-scoped binding keeps the writer alive while an incognito caller is foreground. */
class FilterUpdateClient(private val context: Context, private val changed: () -> Unit,
    private val progress: (String) -> Unit, private val finished: (Boolean) -> Unit,
    private val privateReader: Boolean = false) : AutoCloseable {
    var connected = false; private set
    var updating = false; private set
    private var bound = false
    private var closed = false
    private val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val reloadLock = Mutex()
    private var remote: Messenger? = null
    private val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (closed) return@Handler true
        when (message.what) {
            FilterUpdateService.STATE, FilterUpdateService.FINISHED -> {
                updating = message.data.getBoolean("updating")
                if (!updating && privateReader) {
                    val bundle = Bundle(message.data)
                    val what = message.what
                    // Keep IPC order, but compile private reader snapshots away from the UI.
                    clientScope.launch {
                        reloadLock.withLock {
                            try {
                                withContext(Dispatchers.IO) {
                                    val ids = checkNotNull(bundle.getStringArrayList("sources"))
                                    @Suppress("DEPRECATION")
                                    val reports = bundle.getParcelableArrayList<Bundle>("reports").orEmpty().map {
                                        FilterSourceReport(checkNotNull(it.getString("id")),
                                            FilterSourceStatus.valueOf(checkNotNull(it.getString("status"))),
                                            it.getLong("time"), it.getInt("accepted"), it.getInt("skipped"), it.getString("message"))
                                    }
                                    NetworkManager.reloadCoordinatedSources(context.applicationContext, ids, reports)
                                }
                                if (!closed) {
                                    changed()
                                    if (what == FilterUpdateService.FINISHED) finished(bundle.getBoolean("success"))
                                }
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) {
                                if (!closed) { progress("Could not reload validated rules. Retry the update."); changed(); finished(false) }
                            }
                        }
                    }
                } else {
                    changed()
                    if (message.what == FilterUpdateService.FINISHED) finished(message.data.getBoolean("success"))
                }
            }
            FilterUpdateService.PROGRESS -> { updating = true; progress(message.data.getString("progress").orEmpty()); changed() }
        }
        true
    })
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (closed) return
            if (service == null) { onNullBinding(name); return }
            remote = Messenger(service); connected = true
            send(FilterUpdateService.STATE); changed()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            if (closed) return
            remote = null; connected = false; updating = false
            progress("Filter updater disconnected. Reopen Settings to reconnect."); changed()
        }
        override fun onBindingDied(name: ComponentName?) = onServiceDisconnected(name)
        override fun onNullBinding(name: ComponentName?) = onServiceDisconnected(name)
    }
    fun connect() {
        check(!closed)
        if (!bound) {
            bound = context.bindService(Intent(context, FilterUpdateService::class.java), connection, Context.BIND_AUTO_CREATE)
            if (!bound) { progress("Could not connect to filter updater"); changed() }
        }
    }
    fun update() { if (connected) { updating = true; send(FilterUpdateService.UPDATE); changed() } }
    fun cancel() { if (connected) send(FilterUpdateService.CANCEL) }
    private fun send(what: Int) {
        try { remote?.send(Message.obtain(null, what).apply { replyTo = reply }) }
        catch (_: RemoteException) { connection.onServiceDisconnected(ComponentName(context, FilterUpdateService::class.java)) }
    }
    override fun close() {
        if (closed) return
        closed = true
        clientScope.cancel()
        send(FilterUpdateService.DETACH)
        connected = false; remote = null
        if (bound) { context.unbindService(connection); bound = false }
    }
}
