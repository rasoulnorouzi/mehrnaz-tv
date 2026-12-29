package app.bolbol.tv.core.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import okhttp3.Call
import okhttp3.Request

/** Searches the Wi-Fi for DLNA TVs while collected, emitting the list whenever it grows. */
internal class DlnaDiscovery(
    context: Context,
    private val http: Call.Factory,
    private val address: () -> String?,
    /** Puts the search on the Wi-Fi ([LanNetwork.bind]). */
    private val bind: (DatagramSocket) -> Unit = {},
    private val multicast: InetSocketAddress = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(239.toByte(), -1, -1, -6)), 1900),
) {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    fun devices(): Flow<List<DlnaDevice>> = flow {
        val lock = runCatching { wifi?.createMulticastLock("mehrnaz:cast")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        try {
            val found = LinkedHashMap<String, DlnaDevice>()
            val tried = HashSet<String>()
            while (currentCoroutineContext().isActive) {
                val host = address()
                if (host != null) {
                    for (location in search(host)) {
                        if (!tried.add(location)) continue
                        val device = describe(location)
                        if (device == null) tried.remove(location) else if (found.put(device.udn, device) == null) emit(found.values.toList())
                    }
                }
                delay(PAUSE_MS)
            }
        } finally {
            runCatching { lock?.release() }
        }
    }.flowOn(Dispatchers.IO)

    /** One round: ask, then listen for [LISTEN_MS]. */
    private suspend fun search(host: String): Set<String> {
        val locations = LinkedHashSet<String>()
        try {
            DatagramSocket(InetSocketAddress(host, 0)).use { socket ->
                bind(socket)
                socket.soTimeout = 300
                repeat(2) {
                    for (target in Dlna.SEARCH_TARGETS) {
                        val data = Dlna.searchMessage(target).toByteArray(Charsets.US_ASCII)
                        socket.send(DatagramPacket(data, data.size, multicast))
                    }
                    delay(100)
                }
                val buffer = ByteArray(4096)
                val until = System.nanoTime() + LISTEN_MS * 1_000_000
                while (System.nanoTime() < until && currentCoroutineContext().isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    Dlna.locationOf(String(packet.data, 0, packet.length, Charsets.UTF_8), packet.address.hostAddress.orEmpty())?.let(locations::add)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.i(TAG, "ssdp: ${e.message}")
        }
        return locations
    }

    private fun describe(location: String): DlnaDevice? = try {
        http.newCall(Request.Builder().url(location).build()).execute().use { r ->
            val source = r.body.source()
            if (!r.isSuccessful || source.request(MAX_XML + 1)) null else Dlna.parseDevice(source.buffer.readUtf8(), location)
        }
    } catch (e: IOException) {
        Log.i(TAG, "description: ${e.message}")
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val TAG = "MehrnazCast"
        const val LISTEN_MS = 2_500L
        const val PAUSE_MS = 3_000L
        const val MAX_XML = 512L * 1024
    }
}
