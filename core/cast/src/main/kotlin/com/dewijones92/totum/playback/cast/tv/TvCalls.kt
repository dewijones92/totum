package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.airplay.SrpClient
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.security.MessageDigest

public sealed interface TvAnswer<out T> {
    public data class Yes<T>(val value: T) : TvAnswer<T>

    public data class No(val why: TvRefusal, val waitS: Int = 0, val triesLeft: Int = 0) : TvAnswer<Nothing>

    /** [outOfReach]: no connection came about at all. A device that is there and refuses one is not out of reach. */
    public data class Silent(val reason: String, val outOfReach: Boolean = false) : TvAnswer<Nothing>
}

public class TvCalls(
    host: String,
    port: Int,
    private val tvId: String? = null,
    private val http: UpnpHttp = JdkUpnpHttp(TIMEOUT_MS, followsRedirects = false),
) {
    private val base = "http://${if (':' in host) "[$host]" else host}:$port"

    public class PinAsked internal constructor(internal val offer: TvPairingOffer, internal val tvId: String)

    public class HomeAsked internal constructor(
        internal val phoneId: String,
        internal val secret: String,
        internal val once: String,
    )

    public fun about(): TvAnswer<TvAbout> = ask(TvWire.ABOUT, TvAbout.serializer())

    public fun startPairing(phoneId: String, phoneName: String): TvAnswer<PinAsked> =
        aboutOneWeUnderstand().then { tv ->
            val path = TvWire.path(TvWire.PAIR_START, "phone" to phoneId, "name" to phoneName)
            ask(path, TvPairingOffer.serializer()).then { TvAnswer.Yes(PinAsked(it, tv.id)) }
        }

    public fun finishPairing(
        asked: PinAsked,
        phoneId: String,
        pin: String,
        choice: StayChoice? = null,
    ): TvAnswer<String> {
        val salt = TvWire.bytes(asked.offer.salt)
        val key = TvWire.bytes(asked.offer.key)
        if (salt == null || key == null) return TvAnswer.Silent(NONSENSE)
        val proof = runCatching { SrpClient(pin = pin).processChallenge(salt, key) }.getOrElse {
            Diag.warn(TAG, "dewidebug $NONSENSE", it)
            return TvAnswer.Silent(NONSENSE)
        }
        val path = TvWire.path(
            TvWire.PAIR_FINISH,
            listOf(
                "attempt" to asked.offer.attempt,
                "key" to TvWire.hex(proof.clientPublicKey),
                "proof" to TvWire.hex(proof.clientProof),
            ) + choice.said(),
        )
        return ask(path, TvPairingProof.serializer()).then { theirs ->
            val said = TvWire.bytes(theirs.proof) ?: ByteArray(0)
            if (MessageDigest.isEqual(said, proof.expectedServerProof)) {
                TvAnswer.Yes(TvKeys.secret(proof.sessionKey, phoneId, asked.tvId))
            } else {
                Diag.warn(TAG, "dewidebug the TV could not show that it knows the PIN; not paired")
                TvAnswer.Silent("it does not know the PIN on its own screen")
            }
        }
    }

    public fun invite(
        phoneId: String,
        secret: String,
        screenPort: Int,
        choice: StayChoice? = null,
        expect: (String) -> Unit,
    ): TvAnswer<Unit> =
        aboutOneWeUnderstand().then { provenBy(secret, phoneId) }.then { given ->
            val path = TvWire.path(
                TvWire.COME,
                listOf("phone" to phoneId, "port" to screenPort.toString(), "once" to given.once) + choice.said(),
            )
            val signed = path + TvWire.SIGNATURE + TvKeys.sign(secret, "GET $path")
            expect(TvKeys.screenKey(secret, given.once))
            ask(signed, TvNothing.serializer()).then { TvAnswer.Yes(Unit) }
        }

    /**
     * The first half of letting the TV play from home with no phone there. It has proved that it is the one of this
     * pairing and that it knows what to do with a key, so that none is made for nothing.
     */
    public fun askForHome(phoneId: String, secret: String): TvAnswer<HomeAsked> =
        aboutOneWeUnderstand()
            .then { if (it.home) TvAnswer.Yes(it) else TvAnswer.No(TvRefusal.TV_TOO_OLD) }
            .then { provenBy(secret, phoneId) }
            .then { TvAnswer.Yes(HomeAsked(phoneId, secret, it.once)) }

    public fun giveHome(asked: HomeAsked, key: HomeKey): TvAnswer<Unit> {
        val seal = TvSeal(asked.secret, SealedTo.THE_TV, SealedFor.HOME_KEY)
        val path = TvWire.path(
            TvWire.HOME,
            "phone" to asked.phoneId,
            "once" to asked.once,
            "sealed" to seal.seal(asked.once, key.written()),
        )
        return ask(path, TvNothing.serializer()).then { TvAnswer.Yes(Unit) }
    }

    private fun StayChoice?.said(): List<Pair<String, String>> = listOfNotNull(this?.let { TvWire.STAY to it.word })

    private fun provenBy(secret: String, phoneId: String): TvAnswer<TvOnce> {
        val dare = TvPairing.randomId()
        return ask(TvWire.path(TvWire.ONCE, "phone" to phoneId, "dare" to dare), TvOnce.serializer()).then { given ->
            if (TvKeys.proven(secret, given, dare)) return@then TvAnswer.Yes(given)
            Diag.warn(TAG, "dewidebug what answers at $base cannot prove it is the TV of this pairing; nothing is sent")
            TvAnswer.Silent("it is not the TV ${DeviceWord.thisDevice} is paired with")
        }
    }

    private fun theOneWeKnow(): TvAnswer<TvAbout> = about().then { tv ->
        if (tvId == null || tv.id == tvId) return@then TvAnswer.Yes(tv)
        Diag.warn(TAG, "dewidebug another TV (\"${tv.name}\", ${tv.id}) is at $base now, not $tvId")
        TvAnswer.Silent("another TV is at this address")
    }

    private fun aboutOneWeUnderstand(): TvAnswer<TvAbout> = theOneWeKnow().then { tv ->
        val tooOld = when {
            tv.version < TvWire.OLDEST_UNDERSTOOD -> TvRefusal.TV_TOO_OLD
            TvWire.VERSION < tv.oldest -> TvRefusal.PHONE_TOO_OLD
            else -> null
        }
        if (tooOld != null) {
            val spoken = "speaks=${tv.version} understands from=${tv.oldest}"
            Diag.warn(TAG, "dewidebug $tooOld: \"${tv.name}\" $spoken, this phone speaks ${TvWire.VERSION}")
        }
        if (tooOld == null) TvAnswer.Yes(tv) else TvAnswer.No(tooOld)
    }

    private fun <T> ask(path: String, reads: KSerializer<T>): TvAnswer<T> = try {
        val answer = http.get(base + path)
        if (answer.status == Http.OK) {
            TvAnswer.Yes(TvWire.json.decodeFromString(reads, answer.body))
        } else {
            val no = TvWire.json.decodeFromString(TvNo.serializer(), answer.body)
            val why = TvRefusal.entries.firstOrNull { it.name == no.why } ?: TvRefusal.NOT_UNDERSTOOD
            TvAnswer.No(why, no.waitS, no.triesLeft)
        }
    } catch (e: IOException) {
        silent(path, e)
    } catch (e: SerializationException) {
        silent(path, e)
    }

    private fun silent(path: String, e: Exception): TvAnswer.Silent {
        Diag.warn(TAG, "dewidebug the TV at $base did not answer ${path.substringBefore('?')}", e)
        return TvAnswer.Silent(e.message ?: e.javaClass.simpleName, outOfReach = e.isOutOfReach())
    }

    private fun Exception.isOutOfReach(): Boolean = when (this) {
        is NoRouteToHostException -> true
        is SocketTimeoutException -> message.orEmpty().contains("connect", ignoreCase = true)
        else -> false
    }

    private fun <A, B> TvAnswer<A>.then(next: (A) -> TvAnswer<B>): TvAnswer<B> = when (this) {
        is TvAnswer.Yes -> next(value)
        is TvAnswer.No -> this
        is TvAnswer.Silent -> this
    }

    private companion object {
        const val TAG = "tv-receiver"
        const val TIMEOUT_MS = 6_000
        const val NONSENSE = "the TV's answer made no sense"
    }
}
