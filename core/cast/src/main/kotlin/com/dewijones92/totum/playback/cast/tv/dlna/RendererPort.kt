package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.control.UpnpSoap
import com.dewijones92.totum.playback.cast.control.UpnpXml
import com.dewijones92.totum.playback.cast.discovery.SsdpDiscovery
import com.dewijones92.totum.playback.cast.tv.TvWire
import org.xml.sax.SAXException

internal class RendererPort(
    private val uuid: String,
    private val name: () -> String,
    private val services: List<RendererService>,
    private val events: RendererEvents,
) {
    fun reply(request: HttpRequest): HttpReply {
        val path = request.path.substringBefore('?')
        val service = services.firstOrNull { path.startsWith("/${it.name}/") }
        val what = path.substringAfterLast('/')
        return when {
            !isByNumber(request.header("host")) -> refused(request, "it does not name this TV by number")
            request.method in READS && path == DESCRIPTION -> xml(description())
            service == null -> nothing(Http.NOT_FOUND)
            request.method in READS && what == ABOUT -> xml(service.description())
            request.method == "POST" && what == CONTROL -> called(request, service)
            request.method == "SUBSCRIBE" && what == EVENTS -> subscribe(request, service)
            request.method == "UNSUBSCRIBE" && what == EVENTS -> unsubscribe(request)
            else -> nothing(Http.NOT_FOUND)
        }
    }

    private fun called(request: HttpRequest, service: RendererService): HttpReply {
        val asked = request.header("soapaction")?.trim()?.trim('"')?.substringAfterLast('#').orEmpty()
        val body = request.body
        val length = request.header("content-length")?.toLongOrNull()
        return when {
            asked.isEmpty() -> refused(request, "it has no SOAPACTION")
            body != null -> answer(service, asked, senderOf(request), body)
            length == null -> nothing(Http.LENGTH_REQUIRED)
            else -> nothing(Http.TOO_LARGE)
        }
    }

    private fun answer(service: RendererService, asked: String, sender: Sender, body: ByteArray): HttpReply = try {
        val action = service.actions.firstOrNull { it.name == asked } ?: throw RefusedCall(Refusal.INVALID_ACTION)
        val given = action.answer(Call(sender, UpnpSoap.outputs(body.toString(Charsets.UTF_8))))
        xml(UpnpSoap.envelope(service.type, "${action.name}Response", given))
    } catch (e: RefusedCall) {
        Diag.log(TAG, "dewidebug ${service.name} ${asked.take(NAME_CHARS)} from ${sender.address}: ${e.refusal}")
        fault(e.refusal)
    } catch (e: SAXException) {
        Diag.warn(TAG, "dewidebug ${service.name} ${asked.take(NAME_CHARS)} from ${sender.address} is not XML", e)
        fault(Refusal.INVALID_ARGS)
    }

    private fun subscribe(request: HttpRequest, service: RendererService): HttpReply {
        val sender = senderOf(request)
        val seconds = RendererEvents.secondsIn(request.header("timeout"))
        val id = request.header("sid")
        if (id != null) {
            val isMixed = request.header("callback") != null || request.header("nt") != null
            if (isMixed) return nothing(Http.CLIENT_ERROR)
            return events.renew(id, sender, seconds)?.let(::listening) ?: nothing(Http.PRECONDITION_FAILED)
        }
        val at = RendererEvents.callbackIn(request.header("callback"), request.from)
        if (at == null || request.header("nt") != "upnp:event") {
            Diag.warn(TAG, "dewidebug ${request.from} wants events, but not at its own address")
            return nothing(Http.PRECONDITION_FAILED)
        }
        return events.subscribe(service, sender, at, seconds)?.let(::listening) ?: nothing(Http.UNAVAILABLE)
    }

    private fun unsubscribe(request: HttpRequest): HttpReply {
        val isDone = events.unsubscribe(request.header("sid").orEmpty(), senderOf(request))
        return nothing(if (isDone) Http.OK else Http.PRECONDITION_FAILED)
    }

    private fun listening(to: RendererEvents.Subscribed) =
        nothing(Http.OK, mapOf("SID" to to.id, "TIMEOUT" to "Second-${to.seconds}", "SERVER" to SERVER))

    private fun refused(request: HttpRequest, why: String): HttpReply {
        Diag.warn(TAG, "dewidebug ${request.method.take(NAME_CHARS)} from ${request.from} is refused: $why")
        return nothing(Http.FORBIDDEN)
    }

    private fun isByNumber(host: String?): Boolean = host != null && BY_NUMBER.matches(host.trim())

    private fun description(): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<root xmlns=\"urn:schemas-upnp-org:device-1-0\">")
        append("<specVersion><major>1</major><minor>0</minor></specVersion><device>")
        append("<deviceType>${SsdpDiscovery.MEDIA_RENDERER_ST}</deviceType>")
        append("<friendlyName>${UpnpXml.escape(name())}</friendlyName>")
        append("<manufacturer>Totum</manufacturer><modelName>${TvWire.MODEL}</modelName>")
        append("<UDN>uuid:$uuid</UDN>")
        append("<dlna:X_DLNADOC xmlns:dlna=\"urn:schemas-dlna-org:device-1-0\">DMR-1.50</dlna:X_DLNADOC>")
        append("<serviceList>")
        services.forEach {
            append("<service><serviceType>${it.type}</serviceType>")
            append("<serviceId>urn:upnp-org:serviceId:${it.name}</serviceId>")
            append("<SCPDURL>/${it.name}/$ABOUT</SCPDURL>")
            append("<controlURL>/${it.name}/$CONTROL</controlURL>")
            append("<eventSubURL>/${it.name}/$EVENTS</eventSubURL></service>")
        }
        append("</serviceList></device></root>")
    }

    private fun fault(refusal: Refusal) = xml(
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><s:Fault>" +
            "<faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>" +
            "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>${refusal.code}</errorCode>" +
            "<errorDescription>${refusal.words}</errorDescription></UPnPError>" +
            "</detail></s:Fault></s:Body></s:Envelope>",
        Http.SERVER_ERROR,
    )

    private fun xml(text: String, status: Int = Http.OK): HttpReply {
        val extra = mapOf("EXT" to "", "SERVER" to SERVER)
        return HttpReply.Bytes(status, "text/xml; charset=\"utf-8\"", text.toByteArray(), extra)
    }

    private fun nothing(status: Int, extra: Map<String, String> = emptyMap()) =
        HttpReply.Bytes(status, "text/plain", ByteArray(0), extra)

    companion object {
        private const val TAG = "tv-dlna"
        const val DESCRIPTION = "/description.xml"
        const val SERVER = "Android/1.0 UPnP/1.0 TotumTV/1.0"
        const val MOST_BODY = 64 * 1024
        private const val ABOUT = "scpd.xml"
        private const val CONTROL = "control"
        private const val EVENTS = "events"
        private const val NAME_CHARS = 40
        private val READS = setOf("GET", "HEAD")
        private val BY_NUMBER = Regex("""(\d{1,3}(\.\d{1,3}){3}|\[[0-9a-fA-F:.%\w]+])(:\d{1,5})?""")
    }
}
