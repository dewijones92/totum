package com.dewijones92.totum.playback.cast

import android.os.Handler
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.playback.cast.control.FreshAddressOnce
import kotlin.concurrent.thread

/** What is asked about the source of an item a device refused. It may have to wait, so never on the main thread. */
@UnstableApi
internal class SourceQuestions(
    private val streams: CastStreams,
    private val status: CastStatus,
    private val main: Handler,
) {
    private val freshAddress = FreshAddressOnce()

    fun anotherWay(id: String, then: (String?) -> Unit) {
        thread(name = "cast-refused", isDaemon = true) {
            val sent = streams.refusedThere(id)
            main.post { then(sent) }
        }
    }

    /**
     * An address that ran out is asked for anew, by the app, that knows where the item came from. [now] is read when
     * the source has answered: a person can have jumped or paused by then.
     */
    fun look(id: String, now: () -> CastStepDownWatch.Wanted) {
        thread(name = "cast-source", isDaemon = true) {
            val trouble = streams.sourceTrouble(id)
            val asks = trouble?.reason == Reason.ADDRESS_RAN_OUT && freshAddress.isDue(id)
            Diag.log("cast", "dewidebug $id: the source ${trouble?.why ?: "answers"}; a new address is asked for=$asks")
            trouble?.let { status.sendings(id)?.failed(StepKind.PLAYING, it.onTheCard, id) }
            if (asks && trouble != null) {
                main.post {
                    val wanted = now()
                    status.nearbyRefused(
                        NearbyRefusal(
                            id,
                            trouble.why,
                            wanted.atMs,
                            mayMoveOn = false,
                            wantsANewAddress = true,
                            isPaused = !wanted.playing,
                        ),
                    )
                }
            }
        }
    }
}
