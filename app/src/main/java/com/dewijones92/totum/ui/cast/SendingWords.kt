package com.dewijones92.totum.ui.cast

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import com.dewijones92.totum.R
import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SendNow
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.failure
import com.dewijones92.totum.domain.sending.inOneLine
import com.dewijones92.totum.domain.sending.isPlaying
import com.dewijones92.totum.domain.sending.now
import com.dewijones92.totum.targets.DeviceMarkState
import com.dewijones92.totum.ui.common.deviceStateWords
import java.util.Locale

@Composable
internal fun rememberSendingWords(): SendingWords {
    val resources = LocalResources.current
    return remember(resources) { SendingWords(resources) }
}

/** Puts a [Sending] into words. It adds nothing that is not in it: what is unknown is said to be unknown. */
internal class SendingWords(private val resources: Resources) {

    @Suppress("SpreadOperator")
    fun text(@StringRes id: Int, vararg with: Any): String = resources.getString(id, *with)

    /** The closed card. The name of the device comes last, where a long one does no harm. */
    fun sentence(sending: Sending, paused: Boolean = false): String {
        val wording = when (val now = sending.now(paused)) {
            is SendNow.Failed -> now.step.failedWording(now.why.reason)
            is SendNow.Hangs -> now.step.hangsWording()
            is SendNow.MakingReady -> return makingReady(now, sending.to.name)
            is SendNow.Doing -> now.step.doingWording()
            is SendNow.OnTheDevice -> now.wording() ?: return now.asEverywhere(sending.to.name)
            SendNow.Unknown -> R.string.cast_strip_casting
        }
        return text(wording, sending.to.name)
    }

    /** Whether [sentence] itself says that the picture stays away to save mobile data. */
    fun saysDataIsSaved(sending: Sending, paused: Boolean): Boolean =
        (sending.now(paused) as? SendNow.OnTheDevice)?.wording() == R.string.sending_now_saving_data

    private fun makingReady(now: SendNow.MakingReady, device: String): String {
        val what = when {
            now.picture.isConverted -> R.string.sending_now_converting_picture
            now.sound.isConverted -> R.string.sending_now_converting_sound
            now.picture.isRepackaged -> R.string.sending_now_repackaging
            else -> R.string.sending_now_preparing
        }
        val percent = now.percent ?: return text(what, device)
        return text(what, device) + " " + text(R.string.sending_percent_done, percent)
    }

    fun steps(sending: Sending, nowMs: Long): List<String> = sending.steps.map { step ->
        val time = timeOf(step.state, nowMs)
        val wording = if (step.state is StepState.Done) step.kind.doneWording() else step.kind.wording()
        val label = text(wording, sending.to.name)
        val line = "${step.state.mark} $label"
        if (time == null) line else text(R.string.sending_step_with_time, line, time)
    }

    /** All the steps in one line, while nobody asked for them one by one. */
    fun stepsInShort(sending: Sending): String {
        val done = sending.steps.count { it.state.isOver }
        return when {
            sending.isPlaying -> playsNow(sending.playedAfterMs)
            sending.steps.any { it.state is StepState.Failed } -> text(R.string.sending_steps_failed)
            sending.steps.any { it.state is StepState.Hangs } -> text(R.string.sending_steps_hang)
            else -> text(R.string.sending_steps_done, done.toString(), sending.steps.size.toString())
        }
    }

    private fun playsNow(afterMs: Long?): String =
        if (afterMs == null) {
            text(R.string.sending_steps_plays)
        } else {
            text(R.string.sending_steps_took, duration(afterMs))
        }

    private fun timeOf(state: StepState, nowMs: Long): String? = when (state) {
        is StepState.Going -> {
            val soFar = text(R.string.sending_time_so_far, duration(nowMs - state.startedAtMs))
            state.percent?.let { text(R.string.sending_time_percent, it, soFar) } ?: soFar
        }
        is StepState.Done -> state.tookMs?.let(::duration)
        is StepState.Hangs -> {
            val soFar = duration(nowMs - state.startedAtMs)
            state.usuallyMs?.let { text(R.string.sending_time_usually, soFar, duration(it)) }
                ?: text(R.string.sending_time_so_far, soFar)
        }
        is StepState.Failed -> state.afterMs?.let { text(R.string.sending_time_after, duration(it)) }
        StepState.NotNeeded -> text(R.string.sending_step_not_needed)
        is StepState.CannotSee, StepState.Unknown -> text(R.string.sending_step_not_seen)
        StepState.Waiting -> null
    }

    fun why(why: Why, device: String, withAdvice: Boolean = false): String = listOfNotNull(
        text(why.reason.wording(), device),
        why.said?.words?.takeIf(String::isNotBlank)?.let { text(R.string.sending_it_answered, it) },
        why.reason.advice()?.takeIf { withAdvice }?.let { text(it) },
    ).joinToString(" ")

    /** What "Copy these details" gives: the whole card as it is read, and the line a report has. */
    fun allOf(sending: Sending, nowMs: Long, paused: Boolean): String {
        val parts = listOf(CardPart(text(R.string.sending_steps), steps(sending, nowMs))) + parts(sending)
        val wrong = sending.failure?.let { why(it, sending.to.name, withAdvice = true) }
        val told = listOfNotNull(sentence(sending, paused), wrong) + parts.flatMap { listOf("", it.title) + it.lines }
        return ReportRedactor().redact((told + "" + sending.inOneLine()).joinToString("\n"))
    }

    fun duration(ms: Long): String {
        val length = ms.coerceAtLeast(0)
        val seconds = length / MS_PER_SECOND
        return when {
            length < SHORT_MS -> text(R.string.sending_seconds, oneDecimal(length / MS_PER_SECOND.toDouble()))
            seconds < SECONDS_PER_MINUTE -> text(R.string.sending_seconds, seconds.toString())
            else -> text(
                R.string.sending_minutes,
                (seconds / SECONDS_PER_MINUTE).toString(),
                (seconds % SECONDS_PER_MINUTE).toString(),
            )
        }
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val SECONDS_PER_MINUTE = 60L
        const val SHORT_MS = 10_000L
    }
}

/** A part of the open card. */
internal data class CardPart(val title: String, val lines: List<String>)

private val Part.isConverted: Boolean get() = this is Part.Sent && made is Made.Converted
private val Part.isRepackaged: Boolean get() = this is Part.Sent && made is Made.Repackaged
private val Part.savesData: Boolean get() = this is Part.LeftOut && why.reason == Reason.ON_MOBILE_DATA

private val StepState.isOver: Boolean get() = this is StepState.Done || this == StepState.NotNeeded

private val StepState.mark: String
    get() = when (this) {
        StepState.Waiting -> "▫️"
        is StepState.Going -> "⏳"
        is StepState.Done -> "✅"
        is StepState.Hangs -> "⚠️"
        is StepState.Failed -> "❌"
        StepState.NotNeeded -> "➖"
        is StepState.CannotSee, StepState.Unknown -> "❔"
    }

/** Where there is nothing to add to what the rest of the app calls it, the card uses the same words. */
private fun SendNow.OnTheDevice.asEverywhere(device: String): String =
    deviceStateWords(if (paused) DeviceMarkState.PAUSED else DeviceMarkState.PLAYING, device)

@StringRes
private fun SendNow.OnTheDevice.wording(): Int? = when {
    paused || picture == Part.Unknown -> null
    picture.savesData -> R.string.sending_now_saving_data
    picture is Part.LeftOut -> R.string.sending_now_sound_only
    picture == Part.NotThere -> R.string.sending_now_sound
    sound == Part.NotThere || sound is Part.LeftOut -> R.string.sending_now_picture_only
    nothingWasChanged -> R.string.sending_now_as_it_is
    picture.isConverted -> R.string.sending_now_picture_converted
    sound.isConverted -> R.string.sending_now_sound_converted
    else -> R.string.sending_now_both
}

@StringRes
private fun StepKind.failedWording(why: Reason): Int = when (this) {
    StepKind.FOUND -> R.string.sending_failed_found
    StepKind.CONNECTED -> if (why == Reason.LOST) R.string.sending_failed_lost else R.string.sending_failed_connected
    StepKind.MADE_READY -> R.string.sending_failed_ready
    StepKind.FETCHES_PICTURE, StepKind.FETCHES_SOUND -> R.string.sending_failed_fetch
    StepKind.ASKED_TO_PLAY, StepKind.PLAYING, StepKind.UNKNOWN -> R.string.sending_failed_play
}

@StringRes
private fun StepKind.hangsWording(): Int = when (this) {
    StepKind.FOUND -> R.string.sending_now_finding
    StepKind.CONNECTED -> R.string.sending_hangs_connecting
    StepKind.MADE_READY -> R.string.sending_hangs_ready
    else -> R.string.sending_hangs_start
}

@StringRes
private fun StepKind.doingWording(): Int = when (this) {
    StepKind.FOUND -> R.string.sending_now_finding
    StepKind.CONNECTED -> R.string.sending_now_connecting
    StepKind.MADE_READY -> R.string.sending_now_preparing
    StepKind.ASKED_TO_PLAY -> R.string.sending_now_asking
    else -> R.string.sending_now_starting
}

@StringRes
private fun StepKind.wording(): Int = when (this) {
    StepKind.FOUND -> R.string.sending_step_find
    StepKind.CONNECTED -> R.string.sending_step_connect
    StepKind.MADE_READY -> R.string.sending_step_make_ready
    StepKind.ASKED_TO_PLAY -> R.string.sending_step_ask
    StepKind.FETCHES_PICTURE -> R.string.sending_step_picture
    StepKind.FETCHES_SOUND -> R.string.sending_step_sound
    StepKind.PLAYING -> R.string.sending_step_play
    StepKind.UNKNOWN -> R.string.sending_step_unknown
}

@StringRes
private fun StepKind.doneWording(): Int = when (this) {
    StepKind.FOUND -> R.string.sending_step_found
    StepKind.CONNECTED -> R.string.sending_step_connected
    StepKind.MADE_READY -> R.string.sending_step_ready
    StepKind.ASKED_TO_PLAY -> R.string.sending_step_asked
    StepKind.FETCHES_PICTURE -> R.string.sending_step_picture_done
    StepKind.FETCHES_SOUND -> R.string.sending_step_sound_done
    StepKind.PLAYING -> R.string.sending_step_plays
    StepKind.UNKNOWN -> R.string.sending_step_unknown
}

internal fun oneDecimal(number: Double): String = String.format(Locale.getDefault(), "%.1f", number)
