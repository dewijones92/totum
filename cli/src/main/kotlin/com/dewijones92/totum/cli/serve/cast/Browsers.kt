package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.targets.FoundTarget
import com.dewijones92.totum.cli.serve.targets.TargetKit
import com.dewijones92.totum.cli.serve.targets.TargetSource
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.ScreenHost
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenListeners
import com.dewijones92.totum.playback.cast.ScreenPage
import com.dewijones92.totum.playback.cast.ScreenWords
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.PageFailure
import com.dewijones92.totum.playback.cast.control.ScreenControl

private const val TAG = "browser-target"
private const val POLL_WAIT_MS = 20_000L

internal class BrowserScreens private constructor(
    link: ScreenLink,
    clock: () -> Long,
) : PiScreens(
    link,
    ScreenListeners(
        link,
        TAG,
        ScreenWords(closed = "the browser page was closed", silent = "the browser stopped answering"),
        clock,
    ),
    TAG,
    called = "browsers",
) {
    constructor(
        page: () -> ByteArray = ScreenPage::bundled,
        clock: () -> Long = System::currentTimeMillis,
        pollWaitMs: Long = POLL_WAIT_MS,
    ) : this(ScreenLink(null, page, clock, pollWaitMs, ScreenHost.PI), clock)

    @Volatile
    var onEvicted: (String) -> Unit = {}

    override fun sweep() {
        super.sweep()
        link.evictGone(EVICT_AFTER_MS).forEach { id ->
            listeners.forget(id)
            Diag.log(TAG, "browser $id has not been heard from for ${EVICT_AFTER_MS / MS_PER_MIN} minutes; forgotten")
            onEvicted(id)
        }
    }

    private companion object {
        const val EVICT_AFTER_MS = 600_000L
        const val MS_PER_MIN = 60_000L
    }
}

internal class BrowserControl(
    screenId: String,
    screens: BrowserScreens,
    clock: () -> Long = System::currentTimeMillis,
) : CastControl by ScreenControl(
    screenId,
    screens.link,
    screens.listeners,
    TAG,
    clock,
    wordsFor = { PageFailure.read(it)?.words() },
).listening() {
    override val way: SendWay get() = SendWay.BROWSER
}

internal class BrowserSource(
    private val screens: BrowserScreens,
    private val streams: PiStreams,
) : TargetSource {

    override suspend fun find(fresh: Boolean): List<FoundTarget> {
        if (!streams.available) return emptyList()
        return screens.present().toldApart({ it.name }, { it.id }).map { (screen, label) ->
            FoundTarget(Target(idOf(screen.id), label, TargetKind.BROWSER)) {
                val control = BrowserControl(screen.id, screens)
                TargetKit(ChromecastPlayer(label, control, streams), CastLink(label, control))
            }
        }
    }

    companion object {
        private const val ID_CHARS = 16

        fun idOf(screenId: String): String =
            "browser-" + screenId.lowercase().filter { it.isLetterOrDigit() }.takeLast(ID_CHARS)
    }
}
