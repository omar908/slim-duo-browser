package com.squirrelly.slimbrowser.network

import android.app.Service
import android.content.Intent
import android.os.*

/** All IPC commands run on the default process main looper. No browsing data crosses IPC. */
class FilterUpdateService : Service() {
    private data class Client(val messenger: Messenger, val listener: NetworkManager.UpdateListener,
        val death: IBinder.DeathRecipient)
    private val clients = mutableMapOf<IBinder, Client>()
    private val handler = Handler(Looper.getMainLooper()) { message ->
        val reply = message.replyTo ?: return@Handler true
        when (message.what) {
            STATE -> {
                // Subscribe before reporting an existing automatic/manual update so its
                // completion cannot leave this caller permanently displaying Cancel.
                val client = register(reply)
                NetworkManager.observeUpdate(client.listener)
                send(reply, STATE, "", false)
            }
            UPDATE -> {
                val client = register(reply)
                NetworkManager.downloadAndUpdateBlocklists(this, client.listener)
            }
            CANCEL -> NetworkManager.cancelUpdate()
            DETACH -> unregister(reply.binder)
        }
        true
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val messenger = Messenger(handler)
    override fun onBind(intent: Intent): IBinder {
        // The owner must migrate an old explicit Clear before a private reader can reload.
        NetworkManager.getLastUpdated(this)
        return messenger.binder
    }

    private fun register(reply: Messenger): Client = clients.getOrPut(reply.binder) {
        val listener = object : NetworkManager.UpdateListener {
            override fun onProgress(message: String) { send(reply, PROGRESS, message, false) }
            override fun onFinished(success: Boolean, count: Int) { send(reply, FINISHED, "", success) }
        }
        val death = IBinder.DeathRecipient { mainHandler.post { unregister(reply.binder) } }
        runCatching { reply.binder.linkToDeath(death, 0) }
        Client(reply, listener, death)
    }

    private fun send(reply: Messenger, what: Int, progress: String, success: Boolean) {
        val message = Message.obtain(null, what).apply {
            data = Bundle().apply {
                putString("progress", progress); putBoolean("success", success)
                putBoolean("updating", NetworkManager.isUpdating())
                putStringArrayList("sources", ArrayList(NetworkManager.getActiveSources(this@FilterUpdateService).map { it.url }))
                putParcelableArrayList("reports", ArrayList(NetworkManager.getSourceReports(this@FilterUpdateService).values.map { report ->
                    Bundle().apply {
                        putString("id", report.id); putString("status", report.status.name)
                        putLong("time", report.downloadedAt); putInt("accepted", report.accepted); putInt("skipped", report.skipped)
                        putString("message", report.message?.take(512))
                    }
                }))
            }
        }
        runCatching { reply.send(message) }.onFailure { mainHandler.post { unregister(reply.binder) } }
    }
    private fun unregister(binder: IBinder) {
        clients.remove(binder)?.let {
            NetworkManager.removeUpdateListener(it.listener)
            runCatching { binder.unlinkToDeath(it.death, 0) }
        }
    }
    override fun onDestroy() {
        clients.keys.toList().forEach { unregister(it) }
        super.onDestroy()
    }
    companion object {
        const val STATE = 1; const val UPDATE = 2; const val CANCEL = 3
        const val PROGRESS = 4; const val FINISHED = 5; const val DETACH = 6
    }
}
