package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.playback.CastProblem

public class CastTv(public val name: String, public val screen: CastScreen, public val showsPictures: Boolean = true)

public interface CastTvPort {
    public fun current(): CastTv?
    public fun current(mediaId: String): CastTv? = current()
    public fun videos(
        refused: Map<String, String>,
        sent: Map<String, QualityLabel>,
    )

    public fun problem(now: CastProblem?) {}

    /** Who writes down what happens with this item on its device, for the card, the log and a report. */
    public fun sendings(mediaId: String): SendingRecorder? = null

    public fun failed(mediaId: String, reason: String?) {}

    /** The file of this device that is sent was deleted. Told each time it is asked for. */
    public fun fileGone(mediaId: String) {}

    public fun sourceUnreachable(mediaId: String, reason: String) {
        failed(mediaId, reason)
    }
}
