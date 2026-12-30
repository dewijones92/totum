package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.SCREEN_WRONG_KEY
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import java.io.IOException

internal interface TvWay {
    val phoneId: String

    val toWhom: String

    val inLogs: String

    val base: String

    val homeKey: HomeKey? get() = null

    fun call(name: String, says: List<Pair<String, String>>): UpnpAnswer

    fun poll(says: List<Pair<String, String>>): UpnpAnswer

    fun sentAway(answer: UpnpAnswer): Boolean
}

internal class PhoneWay(
    private val invitation: TvInvitation,
    private val polls: UpnpHttp = JdkUpnpHttp(POLL_READ_MS, CONNECT_MS, followsRedirects = false),
    private val calls: UpnpHttp = JdkUpnpHttp(CALL_READ_MS, CONNECT_MS, followsRedirects = false),
) : TvWay {
    override val phoneId: String get() = invitation.phone.id

    override val toWhom: String get() = invitation.phone.name

    override val inLogs: String get() = invitation.phone.inLogs

    override val base: String get() = invitation.base

    override fun call(name: String, says: List<Pair<String, String>>): UpnpAnswer = calls.get(address(name, says))

    override fun poll(says: List<Pair<String, String>>): UpnpAnswer = polls.get(address("poll", says))

    override fun sentAway(answer: UpnpAnswer): Boolean =
        answer.status == Http.FORBIDDEN || answer.status == Http.CONFLICT || SCREEN_WRONG_KEY in answer.body

    private fun address(name: String, says: List<Pair<String, String>>): String =
        base + TvWire.path("/screen/$name", listOf("key" to invitation.key) + says)

    private companion object {
        const val CONNECT_MS = 5_000
        const val CALL_READ_MS = 5_000
        const val POLL_READ_MS = 30_000
    }
}

/** The home server's gate knows the TV by the token, and what it is let in for by the address (ADR 332). */
internal class HomeWay(
    override val homeKey: HomeKey,
    override val phoneId: String,
    tvId: String,
    private val polls: UpnpHttp = JdkUpnpHttp(POLL_READ_MS, CONNECT_MS, followsRedirects = false),
    private val calls: UpnpHttp = JdkUpnpHttp(CALL_READ_MS, CONNECT_MS, followsRedirects = false),
) : TvWay {
    override val toWhom: String get() = "home"

    override val inLogs: String get() = "the home server"

    override val base: String = "${homeKey.address}/fetch/tv/$tvId"

    override fun call(name: String, says: List<Pair<String, String>>): UpnpAnswer = calls.say(name, says)

    override fun poll(says: List<Pair<String, String>>): UpnpAnswer = polls.say("poll", says)

    /** Anything else can pass: the server is being updated, or something on the way answers for it. */
    override fun sentAway(answer: UpnpAnswer): Boolean = answer.status == Http.UNAUTHORIZED

    /** What went wrong is told without the reason in words, for those name the address. */
    @Suppress("SwallowedException")
    private fun UpnpHttp.say(name: String, says: List<Pair<String, String>>): UpnpAnswer = try {
        post(
            "$base/screen/$name",
            mapOf(HomeServerAuth.HEADER to homeKey.token, "Content-Type" to "application/x-www-form-urlencoded"),
            TvWire.path("", says).removePrefix("?"),
        )
    } catch (e: IOException) {
        throw IOException(e.javaClass.simpleName).apply { stackTrace = e.stackTrace }
    }

    private companion object {
        const val CONNECT_MS = 10_000
        const val CALL_READ_MS = 15_000
        const val POLL_READ_MS = 40_000
    }
}
