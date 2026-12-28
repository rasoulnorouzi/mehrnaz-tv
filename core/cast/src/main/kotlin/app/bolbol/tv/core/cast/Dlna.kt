package app.bolbol.tv.core.cast

import java.io.ByteArrayInputStream
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/** A TV found on the Wi-Fi, from its UPnP description. */
internal data class DlnaDevice(val udn: String, val name: String, val model: String?, val avTransportUrl: String)

/** The text side of UPnP AVTransport: pure functions, unit-tested. */
internal object Dlna {
    const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"

    /** Byte seeking allowed, not transcoded, streaming + background + connection-stall flags. */
    const val CONTENT_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

    val SEARCH_TARGETS = listOf("urn:schemas-upnp-org:device:MediaRenderer:1", AV_TRANSPORT)

    fun searchMessage(target: String): String =
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n"

    /** The LOCATION of a search answer, only if it lives on the host that answered ([sender]). */
    fun locationOf(response: String, sender: String): String? {
        val lines = response.split("\r\n", "\n")
        if (!lines.first().startsWith("HTTP/1.1 200")) return null
        val location = lines.firstOrNull { it.startsWith("location:", ignoreCase = true) }?.substringAfter(':')?.trim() ?: return null
        val uri = runCatching { URI(location) }.getOrNull() ?: return null
        return location.takeIf { uri.scheme == "http" && uri.host == sender }
    }

    /** Null when the device cannot be told what to play. */
    fun parseDevice(xml: String, location: String): DlnaDevice? {
        val root = parse(xml) ?: return null
        val service = root.all("service").firstOrNull { it.text("serviceType")?.startsWith("urn:schemas-upnp-org:service:AVTransport:") == true }
            ?: return null
        val control = service.text("controlURL") ?: return null
        val device = root.all("device").firstOrNull() ?: return null
        val base = root.text("URLBase")?.takeIf { runCatching { URI(it).host == URI(location).host }.getOrDefault(false) } ?: location
        val url = runCatching { URI(base).resolve(control) }.getOrNull() ?: return null
        if (url.host != runCatching { URI(location).host }.getOrNull()) return null
        return DlnaDevice(
            udn = device.text("UDN") ?: location,
            name = device.text("friendlyName")?.takeIf { it.isNotBlank() } ?: "TV",
            model = listOfNotNull(device.text("manufacturer"), device.text("modelName")).joinToString(" ").ifBlank { null },
            avTransportUrl = url.toString(),
        )
    }

    fun soapAction(action: String) = "\"$AV_TRANSPORT#$action\""

    fun envelope(action: String, args: List<Pair<String, String>> = emptyList()): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
        append("<s:Body><u:$action xmlns:u=\"$AV_TRANSPORT\"><InstanceID>0</InstanceID>")
        for ((k, v) in args) append("<$k>").append(esc(v)).append("</$k>")
        append("</u:$action></s:Body></s:Envelope>")
    }

    /**
     * What the TV shows and where its subtitle is. There is no standard for the subtitle, so every known way is given:
     * `pv:subtitleFileUri` (LG, Panasonic, Philips), `sec:CaptionInfo(Ex)` (Samsung) and an extra `res` (VLC, Kodi).
     */
    fun didl(media: LinkMedia): String = buildString {
        val title = listOfNotNull(media.title, media.line).joinToString(" · ")
        append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"")
        append(" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\"")
        append(" xmlns:sec=\"http://www.sec.co.kr/\" xmlns:pv=\"http://www.pv.com/pvns/\">")
        append("<item id=\"${media.id}\" parentID=\"0\" restricted=\"1\"><dc:title>${esc(title)}</dc:title>")
        append("<upnp:class>object.item.videoItem.movie</upnp:class>")
        media.posterUrl?.let { append("<upnp:albumArtURI>${esc(it)}</upnp:albumArtURI>") }
        val srt = media.srtUrl?.let(::esc)
        if (srt != null) {
            append("<sec:CaptionInfo sec:type=\"srt\">$srt</sec:CaptionInfo><sec:CaptionInfoEx sec:type=\"srt\">$srt</sec:CaptionInfoEx>")
        }
        append("<res protocolInfo=\"http-get:*:video/mp4:$CONTENT_FEATURES\"")
        if (srt != null) append(" pv:subtitleFileType=\"SRT\" pv:subtitleFileUri=\"$srt\"")
        append(">${esc(media.relayUrl)}</res>")
        if (srt != null) append("<res protocolInfo=\"http-get:*:text/srt:*\">$srt</res>")
        append("</item></DIDL-Lite>")
    }

    /** The value of response argument [name], e.g. `RelTime`. */
    fun responseValue(xml: String, name: String): String? = parse(xml)?.all(name)?.firstOrNull()?.textContent?.trim()

    /** `1:02:03`, `01:02:03.450` → ms; `NOT_IMPLEMENTED` and junk → null. */
    fun parseTime(value: String?): Long? {
        val parts = value?.trim()?.split(':') ?: return null
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val s = parts[2].substringBefore('/').toDoubleOrNull() ?: return null
        if (h < 0 || m !in 0..59 || s < 0 || s >= 60) return null
        return (h * 3600 + m * 60) * 1000 + (s * 1000).toLong()
    }

    fun formatTime(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return "%02d:%02d:%02d".format(java.util.Locale.US, s / 3600, s / 60 % 60, s % 60)
    }

    fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** No document types: nothing a TV sends needs one, and they are how XML bombs work. */
    private fun parse(xml: String): Element? {
        if (xml.contains("<!DOCTYPE", ignoreCase = true)) return null
        return runCatching {
            DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
                .apply { setErrorHandler(null) }
                .parse(ByteArrayInputStream(xml.trim().toByteArray(Charsets.UTF_8))).documentElement
        }.getOrNull()
    }

    /** This element and everything below with local name [name], in document order. */
    private fun Element.all(name: String): List<Element> {
        val nodes = getElementsByTagNameNS("*", name)
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    /** Text of the direct child [name]. */
    private fun Element.text(name: String): String? {
        var n: Node? = firstChild
        while (n != null) {
            if (n is Element && n.localName == name) return n.textContent.trim()
            n = n.nextSibling
        }
        return null
    }
}
