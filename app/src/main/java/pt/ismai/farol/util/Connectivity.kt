package pt.ismai.farol.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Connection state of the device (complements UnknownHostException). */
interface NetworkStatus {
    fun hasInternet(): Boolean

    /** "Wi-Fi", "Mobile data", "Other" or "No connection" (shown to the user as is). */
    fun connectionType(): String
}

class Connectivity(context: Context) : NetworkStatus {
    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    private fun capabilities(): NetworkCapabilities? =
        manager?.activeNetwork?.let { manager.getNetworkCapabilities(it) }

    override fun hasInternet(): Boolean =
        capabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    /** true while there is no internet; emits again when the default network changes. */
    fun offlineChanges(): Flow<Boolean> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }

            override fun onLost(network: Network) {
                trySend(true)
            }
        }
        trySend(!hasInternet())
        manager?.registerDefaultNetworkCallback(callback)
        awaitClose { manager?.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    override fun connectionType(): String {
        val c = capabilities() ?: return "No connection"
        return when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            else -> "Other"
        }
    }
}
