package com.raouf.grabit.engine

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.raouf.grabit.engine.model.PhoneState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class AndroidPhoneState @Inject constructor(@ApplicationContext private val ctx: Context) : PhoneState {

    private data class State(val online: Boolean, val unmetered: Boolean, val pluggedIn: Boolean)

    private val manager = ctx.getSystemService(ConnectivityManager::class.java)

    override fun isOnline() = current().online

    override fun isUnmetered() = current().unmetered

    override fun isPluggedIn() =
        (ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    override val changes: Flow<Unit> = callbackFlow {
        trySend(current())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(stateOf(caps))
            }

            override fun onLost(network: Network) {
                trySend(stateOf(null))
            }
        }
        val power = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(current())
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        // Not ACTION_POWER_CONNECTED and its opposite: they come before the battery state is up to date
        ctx.registerReceiver(power, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        awaitClose {
            manager.unregisterNetworkCallback(callback)
            ctx.unregisterReceiver(power)
        }
    }.conflate().distinctUntilChanged().drop(1).map { }

    private fun current() = stateOf(manager.activeNetwork?.let(manager::getNetworkCapabilities))

    // VALIDATED matches what JobScheduler requires, and excludes Wi-Fi that still asks for a login page.
    private fun stateOf(caps: NetworkCapabilities?): State {
        val online = caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return State(online, online && caps!!.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED), isPluggedIn())
    }
}
