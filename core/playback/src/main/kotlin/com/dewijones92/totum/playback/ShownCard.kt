package com.dewijones92.totum.playback

import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals

/** Which of the two notification cards is up, the phone's or the device's, and the taking away of the other one. */
@UnstableApi
internal class ShownCard(
    private val context: Context,
    private val session: () -> MediaSession?,
    private val device: () -> RemoteSessionController?,
    private val update: () -> Unit,
) {

    private var shown = Card.PHONE
    private val cleanup = Handler(Looper.getMainLooper())
    private val cancelling = Any()
    private var cancelledACard = false

    fun inputs(): CardInputs {
        val session = session()
        val phone = session?.player
        val device = device()
        val phoneLive = phone != null && phone.currentMediaItem != null && phone.playbackState != Player.STATE_IDLE
        return CardInputs(
            deviceShown = device?.session != null,
            devicePlaying = device?.playing == true,
            phoneHasItem = phoneLive,
            phonePlaying = phoneLive && phone?.playWhenReady == true && phone.playbackState != Player.STATE_ENDED,
        )
    }

    fun reassess(reason: String) {
        val inputs = inputs()
        val choice = NotificationCards.choose(inputs)
        if (choice.card == shown) return
        Diag.log(
            "playback",
            "dewidebug the notification card moves from the $shown to the ${choice.card} because ${choice.why} " +
                "[$reason; $inputs]",
        )
        shown = choice.card
        update()
    }

    fun withdraw(card: Card, why: String) {
        cleanup.removeCallbacksAndMessages(cancelling)
        CLEANUP_DELAYS_MS.forEach { delay ->
            cleanup.postDelayed({ cancelIfItLost(card, why) }, cancelling, delay)
        }
    }

    fun stop() {
        cleanup.removeCallbacksAndMessages(null)
    }

    private fun cancelIfItLost(card: Card, why: String) {
        val id = NotificationCards.notificationIdOf(card)
        if (NotificationCards.choose(inputs()).shows(card) || id !in up()) return
        if (!cancelledACard) {
            cancelledACard = true
            Diag.log("playback", "dewidebug asking Android to remove the $card card ($id): $why")
            cleanup.postDelayed({ sayWhichIsUp(card) }, READ_BACK_MS)
        }
        context.getSystemService(NotificationManager::class.java).cancel(id)
    }

    private fun sayWhichIsUp(lost: Card) {
        cancelledACard = false
        val seen = NotificationCards.readBack(lost, NotificationCards.choose(inputs()), up())
        if (seen.wrong) {
            Vitals.add("playback.wrongCardUp")
            Diag.warn("playback", "dewidebug ${seen.line}")
        } else {
            Diag.log("playback", "dewidebug ${seen.line}")
        }
    }

    private fun up(): Set<Int> {
        val cards = Card.entries.map(NotificationCards::notificationIdOf)
        return context.getSystemService(NotificationManager::class.java).activeNotifications
            .mapNotNullTo(HashSet()) { up -> up.id.takeIf { it in cards } }
    }

    private companion object {
        val CLEANUP_DELAYS_MS = longArrayOf(0L, 1_500L, 5_000L)
        const val READ_BACK_MS = 5_500L
    }
}
