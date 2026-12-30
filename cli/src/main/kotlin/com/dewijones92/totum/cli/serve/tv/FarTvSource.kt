package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.cast.CastLink
import com.dewijones92.totum.cli.serve.cast.ChromecastPlayer
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.cast.toldApart
import com.dewijones92.totum.cli.serve.targets.FoundTarget
import com.dewijones92.totum.cli.serve.targets.TargetDeck
import com.dewijones92.totum.cli.serve.targets.TargetKit
import com.dewijones92.totum.cli.serve.targets.TargetLink
import com.dewijones92.totum.cli.serve.targets.TargetSource
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.playback.cast.ScreenTransportCommand
import com.dewijones92.totum.playback.cast.control.OriginalFirst

internal class FarTvSource(private val tvs: FarTvs, private val streams: PiStreams) : TargetSource {

    override suspend fun find(fresh: Boolean): List<FoundTarget> {
        if (!streams.available) return emptyList()
        return tvs.known().toldApart({ it.name }, { it.id }).map { (tv, label) ->
            val target = Target(tv.id, label, TargetKind.TV, fromAnywhere = true, soundOnly = true)
            FoundTarget(target, checkNotNull(tv.keptAs)) {
                val control = OriginalFirst(label, FarTvControl(tv.id, tvs))
                TargetKit(
                    ChromecastPlayer(label, control, streams, clock = tvs.clock, receiver = tv.id),
                    FarTvLink(tv.id, tvs, CastLink(label, control)),
                )
            }
        }
    }
}

private class FarTvLink(
    private val tv: String,
    private val tvs: FarTvs,
    there: TargetLink,
) : TargetLink by there {
    override val switchedOnByHand: Boolean get() = true

    override val power: TargetPower get() = if (tvs.isHere(tv)) TargetPower.ON else TargetPower.ASLEEP
}

/** What the TV's own remote asks for, done as if a phone had asked. */
internal suspend fun TargetDeck.obey(command: ScreenTransportCommand): TargetState {
    val now = state()
    fun seek(to: Long) = TargetControl(TargetAction.SEEK, positionMs = to.coerceIn(0, now.durationMs ?: Long.MAX_VALUE))
    return control(
        when (command) {
            ScreenTransportCommand.PlayPause ->
                TargetControl(if (now.playing) TargetAction.PAUSE else TargetAction.PLAY)
            ScreenTransportCommand.Next -> TargetControl(TargetAction.NEXT)
            ScreenTransportCommand.Previous -> TargetControl(TargetAction.PREVIOUS)
            ScreenTransportCommand.Back -> seek(now.positionMs - SeekSteps.BACK_MS)
            ScreenTransportCommand.Forward -> seek(now.positionMs + SeekSteps.FORWARD_MS)
            is ScreenTransportCommand.SeekTo -> seek(command.positionMs)
        },
    )
}
