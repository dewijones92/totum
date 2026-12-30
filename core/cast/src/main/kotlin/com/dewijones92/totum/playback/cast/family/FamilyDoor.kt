package com.dewijones92.totum.playback.cast.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import com.dewijones92.totum.playback.cast.tv.PairedPhone
import com.dewijones92.totum.playback.cast.tv.TvAbout
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvMemory
import com.dewijones92.totum.playback.cast.tv.TvNo
import com.dewijones92.totum.playback.cast.tv.TvPairing
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.playback.cast.tv.TvPort
import com.dewijones92.totum.playback.cast.tv.TvRefusal
import com.dewijones92.totum.playback.cast.tv.TvWire
import java.io.IOException

/**
 * The controlled device's side of agreeing on a secret. It is the pairing of a Totum TV, and it is shut until somebody
 * opens it on this device, and shut again once a phone has agreed.
 */
public class FamilyDoor(
    private val id: () -> String,
    private val name: () -> String,
    memory: TvMemory,
    clock: () -> Long = System::currentTimeMillis,
    onShown: (TvPairingShown?) -> Unit,
) {
    @Volatile
    public var isOpen: Boolean = false
        private set

    private val pairing = TvPairing(
        tvId = id,
        memory = lasting(memory),
        clock = clock,
        whyNotNow = { TvRefusal.NOT_ON_SCREEN.takeUnless { isOpen } },
        inLog = { id, _ -> id.filterNot(Char::isISOControl) },
        onShown = { shown ->
            if (shown is TvPairingShown.Paired) isOpen = false
            onShown(shown)
        },
    )
    private val port = TvPort({ TvAbout(id(), name()) }, pairing, memory, clock) {
        Diag.warn(TAG, "dewidebug ${it.phone.id} asked this device to come, which it never does")
    }

    public fun open() {
        Diag.log(TAG, "dewidebug this device lets a phone ask to control it, until one has agreed or its page is left")
        isOpen = true
    }

    public fun shut() {
        if (!isOpen) return
        isOpen = false
        pairing.cancel()
        Diag.log(TAG, "dewidebug this device lets no phone ask to control it any more")
    }

    /** Takes a PIN away that has been there too long. */
    public fun tick(): Unit = pairing.tick()

    public fun reply(from: String, path: String): UpnpAnswer {
        val allowed = isOpen && path.substringBefore('?') in PAIRING
        if (!allowed) {
            val no = TvNo(TvRefusal.NOT_ON_SCREEN.name)
            return UpnpAnswer(SHUT, TvWire.json.encodeToString(TvNo.serializer(), no))
        }
        return when (val reply = port.reply(HttpRequest("GET", path, emptyMap(), from))) {
            is HttpReply.Bytes -> UpnpAnswer(reply.status, reply.body.toString(Charsets.UTF_8))
            is HttpReply.Stream -> UpnpAnswer(SHUT, "{}")
        }
    }

    public companion object {
        private const val TAG = "family"

        /** Nobody visits a device of their own: whoever has agreed stays until one of the two ends it. */
        private fun lasting(memory: TvMemory) = object : TvMemory by memory {
            override fun keep(phone: PairedPhone) = memory.keep(PairedPhone(phone.id, phone.name, phone.secret))
        }

        private const val SHUT = 403
        private val PAIRING = setOf(TvWire.ABOUT, TvWire.PAIR_START, TvWire.PAIR_FINISH)

        /** The phone's side: the calls to a TV, with [ask] in the place of the network. */
        public fun callsTo(device: String, ask: (path: String) -> UpnpAnswer): TvCalls =
            TvCalls("family", 1, device, http = InPlaceOfTheNetwork(ask))
    }
}

private class InPlaceOfTheNetwork(private val ask: (path: String) -> UpnpAnswer) : UpnpHttp {
    override fun get(url: String): UpnpAnswer = ask("/" + url.substringAfter("://").substringAfter('/'))

    override fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer =
        throw IOException("pairing only asks")
}
