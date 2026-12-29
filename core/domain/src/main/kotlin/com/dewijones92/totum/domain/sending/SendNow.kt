package com.dewijones92.totum.domain.sending

/** The one thing to say about a [Sending] at this moment: all that the card's closed sentence is made of. */
public sealed interface SendNow {

    public data class Failed(val step: StepKind, val why: Why) : SendNow

    public data class Hangs(val step: StepKind, val startedAtMs: Long, val usuallyMs: Long?) : SendNow

    /** Repackaging or converting, or getting ready in a way that is not known yet. */
    public data class MakingReady(val picture: Part, val sound: Part, val percent: Int?) : SendNow

    public data class Doing(val step: StepKind) : SendNow

    public data class OnTheDevice(val paused: Boolean, val picture: Part, val sound: Part) : SendNow {
        val nothingWasChanged: Boolean get() = listOf(picture, sound).all { it.isAsItIs || it == Part.NotThere }
    }

    public data object Unknown : SendNow
}

/** A failure comes before a step that hangs, that before one that is going on, and only then what plays. */
public fun Sending.now(paused: Boolean = false): SendNow {
    val failed = steps.firstOfState<StepState.Failed>()
    val hangs = steps.firstOfState<StepState.Hangs>()
    val going = steps.firstOfState<StepState.Going>()
    return when {
        failed != null -> SendNow.Failed(failed.first, failed.second.why)
        hangs != null -> SendNow.Hangs(hangs.first, hangs.second.startedAtMs, hangs.second.usuallyMs)
        going?.first == StepKind.MADE_READY -> SendNow.MakingReady(picture, sound, going.second.percent)
        going != null -> SendNow.Doing(going.first)
        isPlaying || (paused && nextStep() == StepKind.PLAYING) -> SendNow.OnTheDevice(paused, picture, sound)
        else -> nextStep()?.let(SendNow::Doing) ?: SendNow.Unknown
    }
}

public val Sending.isPlaying: Boolean
    get() = steps.any { it.kind == StepKind.PLAYING && it.state is StepState.Done }

/** Why it does not play. Null while nothing has failed. */
public val Sending.failure: Why?
    get() = steps.firstOfState<StepState.Failed>()?.second?.why

/** Whether the steps open by themselves: only while one of them hangs or has failed. */
public val Sending.needsALook: Boolean
    get() = steps.any { it.state is StepState.Hangs || it.state is StepState.Failed }

/** The volume boost is on, and the device gets the sound without it. */
public val Sending.leavesTheBoostOut: Boolean
    get() = without.any { it.extra == Extra.BOOST }

private val Part.isAsItIs: Boolean get() = this is Part.Sent && made == Made.AsItIs

private fun Sending.nextStep(): StepKind? = steps.firstOrNull { it.state == StepState.Waiting }?.kind

private inline fun <reified S : StepState> List<Step>.firstOfState(): Pair<StepKind, S>? =
    firstNotNullOfOrNull { step -> (step.state as? S)?.let { step.kind to it } }
