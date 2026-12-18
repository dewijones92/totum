package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import kotlinx.coroutines.delay

const val WARNING_BANNER_VISIBLE_MS = 5_000L

const val PADS_STATUS_BAR_SUFFIX = "-pads-status-bar"

data class BannerContent(val title: String, val lines: List<String>, val broken: Boolean = false)

enum class BannerAppearance(val hides: Boolean) {
    FIRST(true),
    CHANGED(true),
    RESTARTED(true),
    STILL_HIDDEN(false),
    BROKEN(false),
}

class BannerVisibility(
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = { Diag.log(LOG_TAG, it) },
) {
    private val hidden = mutableStateMapOf<String, BannerContent>()
    private val lastSeen = HashMap<String, BannerContent>()

    fun isHidden(tag: String, content: BannerContent): Boolean = !content.broken && hidden[tag] == content

    fun isUp(tag: String, content: BannerContent?): Boolean = content != null && !isHidden(tag, content)

    fun appeared(tag: String, content: BannerContent): BannerAppearance {
        val before = lastSeen.put(tag, content)
        val appearance = when {
            content.broken -> BannerAppearance.BROKEN
            before == content && hidden[tag] == content -> BannerAppearance.STILL_HIDDEN
            before == content -> BannerAppearance.RESTARTED
            before == null -> BannerAppearance.FIRST
            else -> BannerAppearance.CHANGED
        }
        if (appearance != BannerAppearance.STILL_HIDDEN) hidden.remove(tag)
        say(tag, content, reasonFor(appearance), stateFor(appearance, Diag.formatTime(clock())))
        if (appearance != BannerAppearance.STILL_HIDDEN) {
            Vitals.add(if (content.broken) "banner.brokenShown" else "banner.warningsShown")
        }
        return appearance
    }

    fun hideAfterTimeout(tag: String, content: BannerContent) {
        if (content.broken || lastSeen[tag] != content) return
        hidden[tag] = content
        say(tag, content, "hidden after $SECONDS s", "hidden at ${Diag.formatTime(clock())} after $SECONDS s, still up")
        Vitals.add("banner.warningsHiddenAfterTimeout")
    }

    fun gone(tag: String) {
        val content = lastSeen.remove(tag) ?: return
        val wasHidden = hidden.remove(tag) != null
        val how = if (wasHidden) "its problem ended, after it had hidden" else "its problem ended while it showed"
        say(tag, content, "gone: $how", "not up, ended at ${Diag.formatTime(clock())} ($how)")
    }

    suspend fun watch(tag: String, content: BannerContent?) {
        if (content == null) {
            gone(tag)
            return
        }
        if (appeared(tag, content).hides) {
            delay(WARNING_BANNER_VISIBLE_MS)
            hideAfterTimeout(tag, content)
        }
    }

    private fun say(tag: String, content: BannerContent, reason: String, state: String) {
        log(
            "dewidebug banner $tag: $reason [broken=${content.broken}] \"${content.title}\" " +
                content.lines.joinToString(" | "),
        )
        Vitals.set("banner.$tag", "$state [broken=${content.broken}] \"${content.title}\"")
    }

    private fun reasonFor(appearance: BannerAppearance): String = when (appearance) {
        BannerAppearance.FIRST -> "shown: a warning, it hides after $SECONDS s"
        BannerAppearance.CHANGED -> "shown again: message changed, a warning, it hides after $SECONDS s"
        BannerAppearance.RESTARTED ->
            "shown again: the banners left the screen before it hid, so its $SECONDS s start again"
        BannerAppearance.STILL_HIDDEN -> "kept hidden: the same message already hid after $SECONDS s"
        BannerAppearance.BROKEN -> "kept: broken, it stays up as long as the problem lasts"
    }

    private fun stateFor(appearance: BannerAppearance, time: String): String = when (appearance) {
        BannerAppearance.STILL_HIDDEN -> "hidden: the same message was seen again at $time and stays hidden"
        BannerAppearance.BROKEN -> "up since $time, stays up while the problem lasts"
        else -> "shown at $time, hides after $SECONDS s"
    }

    private companion object {
        const val LOG_TAG = "banner"
        const val SECONDS = WARNING_BANNER_VISIBLE_MS / 1000
    }
}

@Composable
fun rememberBannerVisibility(): BannerVisibility = remember { BannerVisibility() }

fun padsStatusBarTag(tag: String): String = tag + PADS_STATUS_BAR_SUFFIX
