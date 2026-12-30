package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.SCREEN_WRONG_KEY
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import com.dewijones92.totum.playback.cast.control.UpnpHttp

internal interface TvWay {
    val phoneId: String

    val toWhom: String

    val inLogs: String

    val base: String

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
