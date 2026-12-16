package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R
import java.util.concurrent.atomic.AtomicBoolean

internal interface TrackerConnection {
    fun online(): Boolean
    fun observe(update: (Boolean) -> Unit): () -> Unit
}

internal fun trackerInternetAvailable(capabilities:NetworkCapabilities?):Boolean =
    capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

internal class AndroidTrackerConnection(context: Context):TrackerConnection {
    private val manager=context.applicationContext.getSystemService(ConnectivityManager::class.java)
    override fun online():Boolean = runCatching {
        val capabilities=manager?.getNetworkCapabilities(manager.activeNetwork)
        trackerInternetAvailable(capabilities)
    }.getOrDefault(false)
    override fun observe(update:(Boolean)->Unit):()->Unit {
        val active=AtomicBoolean(true)
        val handler=Handler(Looper.getMainLooper())
        fun publish(){handler.post{if(active.get())update(online())}}
        val callback=object:ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network:Network)=publish()
            override fun onLost(network:Network)=publish()
            override fun onCapabilitiesChanged(network:Network,capabilities:NetworkCapabilities)=publish()
        }
        val registered=runCatching {manager?.registerDefaultNetworkCallback(callback);manager!=null}.getOrDefault(false)
        publish()
        return {active.set(false);if(registered)runCatching{manager?.unregisterNetworkCallback(callback)};Unit}
    }
}

/** User leaves reset entry permission; a connection drop within an admitted visit does not. */
internal class TrackerEntrySession {
    var admitted by mutableStateOf(false);private set
    fun accept(online:Boolean){if(online)admitted=true}
    fun leave(){admitted=false}
}

@Composable
internal fun TrackerInternetGate(session:TrackerEntrySession,connection:TrackerConnection,content:@Composable ()->Unit) {
    var online by remember(connection){mutableStateOf(connection.online())}
    DisposableEffect(connection) {
        val cancel=connection.observe {online=it}
        onDispose {cancel()}
    }
    SideEffect {session.accept(online)}
    if(!online && !session.admitted) {
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.tracker_internet_required),style=MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.tracker_internet_entry_help),style=MaterialTheme.typography.bodyMedium)
            ModuleButton(onClick={online=connection.online()}) {Text(stringResource(R.string.tracker_check_connection))}
        }
        return
    }
    if(!online)Text(stringResource(R.string.tracker_connection_lost),style=MaterialTheme.typography.labelMedium,
        color=MaterialTheme.colorScheme.onSurfaceVariant)
    content()
}
