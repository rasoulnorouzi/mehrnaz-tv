package app.bolbol.tv.core.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import javax.net.SocketFactory

/**
 * The Wi-Fi itself, for talking to TVs. A VPN (or mobile data, on a Wi-Fi without internet) is otherwise the way out for
 * everything the app sends, and the TV is not at the other end of it.
 *
 * A VPN may forbid going around it (most do, unless "allow LAN" is on). Then sockets stay as they are and the picker
 * explains why no TV is found ([vpnActive]).
 */
internal class LanNetwork(context: Context) {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    /** This app's traffic goes through a VPN (false when the VPN leaves this app out). */
    fun vpnActive(): Boolean = guarded { cm?.activeNetwork?.let(::has)?.invoke(NetworkCapabilities.TRANSPORT_VPN) } ?: false

    private fun wifi(): Network? = guarded {
        @Suppress("DEPRECATION") // Still the only way to list networks without waiting for a callback.
        cm?.allNetworks?.firstOrNull { n ->
            val has = has(n)
            !has(NetworkCapabilities.TRANSPORT_VPN) && (has(NetworkCapabilities.TRANSPORT_WIFI) || has(NetworkCapabilities.TRANSPORT_ETHERNET))
        }
    }

    private fun has(network: Network): (Int) -> Boolean {
        val caps = cm?.getNetworkCapabilities(network)
        return { caps?.hasTransport(it) == true }
    }

    fun bind(socket: DatagramSocket) = binding { it.bindSocket(socket) }

    /** For OkHttp: every socket to a TV starts on the Wi-Fi. */
    val socketFactory: SocketFactory = object : SocketFactory() {
        override fun createSocket() = Socket().also { s -> binding { it.bindSocket(s) } }
        override fun createSocket(host: String, port: Int) = createSocket().apply { connect(java.net.InetSocketAddress(host, port)) }
        override fun createSocket(host: InetAddress, port: Int) = createSocket().apply { connect(java.net.InetSocketAddress(host, port)) }
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int) = createSocket(host, port)
        override fun createSocket(host: InetAddress, port: Int, localHost: InetAddress, localPort: Int) = createSocket(host, port)
    }

    private inline fun binding(bind: (Network) -> Unit) {
        val network = wifi() ?: return // A hotspot is no Network; Android reaches its guests without help.
        try {
            bind(network)
        } catch (e: IOException) {
            Log.i(TAG, "not on the Wi-Fi: ${e.message}") // EPERM: the VPN does not allow it.
        }
    }

    private inline fun <T> guarded(block: () -> T?): T? = try {
        block()
    } catch (e: RuntimeException) {
        Log.i(TAG, "networks: ${e.message}")
        null
    }

    private companion object {
        const val TAG = "MehrnazCast"
    }
}
