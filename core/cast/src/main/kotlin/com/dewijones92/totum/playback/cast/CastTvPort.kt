package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.playback.CastCodecStep
import com.dewijones92.totum.playback.CastProblem
import com.dewijones92.totum.playback.CastStage

public class CastTv(public val name: String, public val screen: CastScreen)

public interface CastTvPort {
    public fun current(): CastTv?
    public fun current(mediaId: String): CastTv? = current()
    public fun videos(
        refused: Map<String, String>,
        sent: Map<String, QualityLabel>,
        fetchingHeights: Map<String, Int>,
        droppedFrom: Map<String, Int>,
    )
    public fun problem(now: CastProblem?)

    public fun codecSteps(steps: Map<String, CastCodecStep>) {}

    /** Who writes down what happens with this item on its device, for the card, the log and a report. */
    public fun sendings(mediaId: String): SendingRecorder? = null

    public fun stage(mediaId: String, now: CastStage?, percent: Int? = null) {}

    public fun failed(mediaId: String, reason: String?) {}

    public fun sourceUnreachable(mediaId: String, reason: String) {
        failed(mediaId, reason)
    }
}
