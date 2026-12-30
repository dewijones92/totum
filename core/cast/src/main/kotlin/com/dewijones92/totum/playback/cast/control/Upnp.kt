package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.common.SafeXml
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.SAXException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

public class UpnpAnswer(public val status: Int, public val body: String)

public interface UpnpHttp {
    public fun get(url: String): UpnpAnswer
    public fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer

    /** The same way out of the phone, for a question that may not take longer than this. */
    public fun within(timeoutMs: Int): UpnpHttp = this
}

public class JdkUpnpHttp(
    private val timeoutMs: Int = TIMEOUT_MS,
    private val connectMs: Int = timeoutMs,
    private val followsRedirects: Boolean = true,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : UpnpHttp {

    override fun get(url: String): UpnpAnswer = exchange(url, "GET", emptyMap(), null)

    override fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer =
        exchange(url, "POST", headers, body)

    override fun within(timeoutMs: Int): UpnpHttp =
        JdkUpnpHttp(timeoutMs, minOf(connectMs, timeoutMs), followsRedirects, openConnection)

    private fun exchange(url: String, method: String, headers: Map<String, String>, body: String?): UpnpAnswer {
        val connection = openConnection(URL(url))
        try {
            connection.requestMethod = method
            connection.connectTimeout = connectMs
            connection.instanceFollowRedirects = followsRedirects
            connection.readTimeout = timeoutMs
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status < HTTP_ERROR) connection.inputStream else connection.errorStream
            return UpnpAnswer(status, stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 8_000
        const val HTTP_ERROR = 400
    }
}

public class UpnpFault(
    public val code: Int?,
    public val description: String?,
    public val status: Int,
) : IOException("UPnP error ${code ?: "?"} ${description ?: ""} (HTTP $status)".trim())

public class UpnpService(public val type: String, public val controlUrl: String)

public class UpnpDevice(
    public val friendlyName: String?,
    public val model: String?,
    public val services: List<UpnpService>,
) {

    public fun service(kind: String): UpnpService? = services.firstOrNull { it.type.contains(":$kind:") }

    public companion object {
        public const val AV_TRANSPORT: String = "AVTransport"
        public const val RENDERING_CONTROL: String = "RenderingControl"
        public const val CONNECTION_MANAGER: String = "ConnectionManager"

        public fun parse(xml: String, descriptionUrl: String): UpnpDevice {
            val root = UpnpXml.parse(xml).documentElement
            val base = UpnpXml.first(root, "URLBase")?.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: descriptionUrl
            val device = UpnpXml.first(root, "device")
            val services = UpnpXml.all(root, "service").mapNotNull { service ->
                val type = UpnpXml.first(service, "serviceType")?.textContent?.trim()
                val control = UpnpXml.first(service, "controlURL")?.textContent?.trim()
                if (type.isNullOrEmpty() || control.isNullOrEmpty()) {
                    null
                } else {
                    UpnpService(type, URI(base).resolve(control).toString())
                }
            }
            return UpnpDevice(
                device?.let { UpnpXml.first(it, "friendlyName")?.textContent?.trim() },
                device?.let { UpnpXml.first(it, "modelName")?.textContent?.trim() },
                services,
            )
        }
    }
}

public object UpnpXml {
    public fun parse(xml: String): Document = SafeXml.parse("UpnpXml", xml, namespaceAware = true)

    public fun all(from: Element, local: String): List<Element> {
        val found = from.getElementsByTagNameNS("*", local)
        return (0 until found.length).map { found.item(it) as Element }
    }

    public fun first(from: Element, local: String): Element? = all(from, local).firstOrNull()

    public fun children(from: Element): List<Element> =
        (0 until from.childNodes.length).map { from.childNodes.item(it) }.filter { it.nodeType == Node.ELEMENT_NODE }
            .map { it as Element }

    public fun escape(text: String): String = buildString {
        text.forEach {
            when (it) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(it)
            }
        }
    }
}

public class UpnpSoap(private val http: UpnpHttp) {

    public fun call(
        service: UpnpService,
        action: String,
        arguments: List<Pair<String, String>> = emptyList(),
    ): Map<String, String> {
        val body = envelope(service.type, action, arguments)
        val answer = http.post(
            service.controlUrl,
            mapOf(
                "Content-Type" to "text/xml; charset=\"utf-8\"",
                "SOAPACTION" to "\"${service.type}#$action\"",
            ),
            body,
        )
        if (answer.status !in OK_RANGE) throw fault(answer)
        if (answer.body.isBlank()) return emptyMap()
        return try {
            outputs(answer.body)
        } catch (e: SAXException) {
            throw IOException("$action was answered with something that is not XML (HTTP ${answer.status})", e)
        }
    }

    private fun fault(answer: UpnpAnswer): UpnpFault {
        val parsed = runCatching { UpnpXml.parse(answer.body).documentElement }.getOrNull()
        val code = parsed?.let { UpnpXml.first(it, "errorCode")?.textContent?.trim()?.toIntOrNull() }
        val text = parsed?.let { UpnpXml.first(it, "errorDescription")?.textContent?.trim() }
        return UpnpFault(code, text, answer.status)
    }

    public companion object {
        private val OK_RANGE = 200..299

        public fun envelope(type: String, action: String, arguments: List<Pair<String, String>>): String = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
            append("<u:$action xmlns:u=\"$type\">")
            arguments.forEach { (name, value) -> append("<$name>${UpnpXml.escape(value)}</$name>") }
            append("</u:$action></s:Body></s:Envelope>")
        }

        public fun outputs(xml: String): Map<String, String> {
            val root = UpnpXml.parse(xml).documentElement
            val body = UpnpXml.first(root, "Body") ?: return emptyMap()
            val response = UpnpXml.children(body).firstOrNull() ?: return emptyMap()
            return UpnpXml.children(response).associate { it.localName to it.textContent.orEmpty() }
        }
    }
}

public object Didl {
    private const val SEC = " xmlns:sec=\"http://www.sec.co.kr/\""

    public const val MUSIC: String = "object.item.audioItem.musicTrack"
    public const val VIDEO: String = "object.item.videoItem"
    public const val PHOTO: String = "object.item.imageItem.photo"

    public fun item(
        title: String,
        url: String,
        protocolInfo: String,
        upnpClass: String,
        file: FileFacts? = null,
        subtitles: SubtitlesBeside? = null,
    ): String =
        "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\"${if (subtitles == null) "" else SEC}>" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${UpnpXml.escape(title)}</dc:title>" +
            "<upnp:class>$upnpClass</upnp:class>" +
            "<res protocolInfo=\"${UpnpXml.escape(protocolInfo)}\"${facts(file)}>${UpnpXml.escape(url)}</res>" +
            "${beside(subtitles)}</item></DIDL-Lite>"

    /** The standard has a second resource for them. Some makes read only the element that one of them added. */
    private fun beside(subtitles: SubtitlesBeside?): String {
        if (subtitles == null) return ""
        val url = UpnpXml.escape(subtitles.url)
        return "<res protocolInfo=\"http-get:*:${UpnpXml.escape(subtitles.type)}:*\">$url</res>" +
            "<sec:CaptionInfoEx sec:type=\"srt\">$url</sec:CaptionInfoEx>"
    }

    public fun protocolInfo(mime: String, file: FileFacts? = null): String =
        "http-get:*:$mime:${file?.kind?.let(DlnaFile::featuresOf) ?: "*"}"

    private fun facts(file: FileFacts?): String {
        val duration = file?.durationMs?.takeIf { it > 0 }
        return listOfNotNull(
            file?.let { " size=\"${it.bytes}\"" },
            duration?.let { " duration=\"${UpnpTime.formatExact(it)}\"" },
        ).joinToString("")
    }
}

public object DlnaFile {
    private const val ANY_BYTES_CAN_BE_ASKED_FOR = "DLNA.ORG_OP=01"
    private const val NOT_CONVERTED = "DLNA.ORG_CI=0"
    private const val HOW_IT_MAY_BE_FETCHED = "DLNA.ORG_FLAGS=01700000000000000000000000000000"
    private const val ALL_OF_IT_AT_ONCE = "DLNA.ORG_FLAGS=00F00000000000000000000000000000"

    public const val FEATURES: String = "$ANY_BYTES_CAN_BE_ASKED_FOR;$NOT_CONVERTED;$HOW_IT_MAY_BE_FETCHED"
    private const val OF_A_PHOTO = "$ANY_BYTES_CAN_BE_ASKED_FOR;$NOT_CONVERTED;$ALL_OF_IT_AT_ONCE"

    public fun featuresOf(file: FileKind): String = if (file.still) OF_A_PHOTO else FEATURES
}

public object UpnpTime {
    private const val SECONDS = 60
    private const val HOUR = 3600
    private const val MS = 1000L
    private const val PARTS = 3

    public fun format(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / MS).toInt()
        return "%d:%02d:%02d".format(Locale.ROOT, total / HOUR, total % HOUR / SECONDS, total % SECONDS)
    }

    public fun formatExact(ms: Long): String = "%s.%03d".format(Locale.ROOT, format(ms), ms.coerceAtLeast(0) % MS)

    public fun parse(text: String?): Long? {
        val clean = text?.trim()?.substringBefore('/')
            ?.takeIf { it.isNotEmpty() && !it.startsWith("NOT_") } ?: return null
        val sign = if (clean.startsWith("-")) -1 else 1
        val parts = clean.removePrefix("-").removePrefix("+").split(':')
        if (parts.size != PARTS) return null
        val hours = parts[0].toLongOrNull() ?: return null
        val minutes = parts[1].toLongOrNull() ?: return null
        val seconds = parts[2].toDoubleOrNull() ?: return null
        return sign * ((hours * HOUR + minutes * SECONDS) * MS + (seconds * MS).toLong())
    }
}
