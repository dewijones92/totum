package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import kotlinx.coroutines.delay

const val WARNING_BANNER_VISIBLE_MS = 5_000L

const val PADS_STATUS_BAR_SUFFIX = "-pads-status-bar"

@JvmInline
value class BannerIdentity(val name: String)

data class BannerContent(
    val identity: BannerIdentity,
    val title: String,
    val lines: List<String>,
    val broken: Boolean = false,
)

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
    private val formatTime: (Long) -> String = Breadcrumbs::formatTime,
) {
    private val hidden = mutableStateMapOf<String, BannerIdentity>()
    private val lastSeen = HashMap<String, BannerContent>()
    private val rewordings = HashMap<String, Int>()

    fun isHidden(tag: String, content: BannerContent): Boolean = !content.broken && hidden[tag] == content.identity

    fun isUp(tag: String, content: BannerContent?): Boolean = content != null && !isHidden(tag, content)

    fun appeared(tag: String, content: BannerContent): BannerAppearance {
        val before = lastSeen.put(tag, content)
        val sameProblem = before.isSameProblemAs(content)
        val appearance = when {
            content.broken -> BannerAppearance.BROKEN
            sameProblem && hidden[tag] == content.identity -> BannerAppearance.STILL_HIDDEN
            sameProblem -> BannerAppearance.RESTARTED
            before == null -> BannerAppearance.FIRST
            else -> BannerAppearance.CHANGED
        }
        if (appearance != BannerAppearance.STILL_HIDDEN) {
            hidden.remove(tag)
            rewordings.remove(tag)
        }
        say(tag, content, reasonFor(appearance, before), stateFor(appearance, formatTime(clock())))
        if (appearance != BannerAppearance.STILL_HIDDEN) {
            Vitals.add(if (content.broken) "banner.brokenShown" else "banner.warningsShown")
        }
        return appearance
    }

    fun reworded(tag: String, content: BannerContent) {
        val before = lastSeen[tag] ?: return
        if (!before.isSameProblemAs(content) || before == content) return
        lastSeen[tag] = content
        val count = (rewordings[tag] ?: 0) + 1
        rewordings[tag] = count
        Vitals.add("banner.rewordings")
        val now = formatTime(clock())
        val (reason, state) = when {
            content.broken ->
                "same problem, new wording (rewording $count), stays up: broken" to
                    "up, reworded at $now, stays up while the problem lasts"
            isHidden(tag, content) ->
                "kept hidden: same problem, new wording (rewording $count since it showed)" to
                    "hidden: reworded at $now, the same problem, stays hidden"
            else ->
                "same problem, new wording while up (rewording $count): the text updates, its $SECONDS s go on" to
                    "shown, reworded at $now, hides $SECONDS s after it appeared"
        }
        keepState(tag, content, state)
        if (count == 1 || count % REWORDED_LOG_EVERY == 0) say(tag, content, reason, state)
    }

    fun hideAfterTimeout(tag: String, content: BannerContent) {
        val now = lastSeen[tag]?.takeIf { it.isSameProblemAs(content) } ?: return
        if (content.broken) return
        hidden[tag] = content.identity
        say(tag, now, "hidden after $SECONDS s", "hidden at ${formatTime(clock())} after $SECONDS s, still up")
        Vitals.add("banner.warningsHiddenAfterTimeout")
    }

    fun gone(tag: String) {
        val content = lastSeen.remove(tag) ?: return
        rewordings.remove(tag)
        val wasHidden = hidden.remove(tag) != null
        val how = if (wasHidden) "its problem ended, after it had hidden" else "its problem ended while it showed"
        say(tag, content, "gone: $how", "not up, ended at ${formatTime(clock())} ($how)")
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
            "dewidebug banner $tag: $reason [identity=${content.identity.name} broken=${content.broken}] " +
                "\"${content.title}\" " + content.lines.joinToString(" | "),
        )
        keepState(tag, content, state)
    }

    private fun keepState(tag: String, content: BannerContent, state: String) {
        Vitals.set(
            "banner.$tag",
            "$state [identity=${content.identity.name} broken=${content.broken}] \"${content.title}\"",
        )
    }

    private fun reasonFor(appearance: BannerAppearance, before: BannerContent?): String = when (appearance) {
        BannerAppearance.FIRST -> "shown: a warning, it hides after $SECONDS s"
        BannerAppearance.CHANGED ->
            "shown again: a different problem (was ${before?.identity?.name} broken=${before?.broken}), " +
                "a warning, it hides after $SECONDS s"
        BannerAppearance.RESTARTED ->
            "shown again: the banners left the screen before it hid, so its $SECONDS s start again"
        BannerAppearance.STILL_HIDDEN -> "kept hidden: the same problem already hid after $SECONDS s"
        BannerAppearance.BROKEN -> "kept: broken, it stays up as long as the problem lasts"
    }

    private fun stateFor(appearance: BannerAppearance, time: String): String = when (appearance) {
        BannerAppearance.STILL_HIDDEN -> "hidden: the same problem was seen again at $time and stays hidden"
        BannerAppearance.BROKEN -> "up since $time, stays up while the problem lasts"
        else -> "shown at $time, hides after $SECONDS s"
    }

    private companion object {
        const val LOG_TAG = "banner"
        const val SECONDS = WARNING_BANNER_VISIBLE_MS / 1000
        const val REWORDED_LOG_EVERY = 20
    }
}

private fun BannerContent?.isSameProblemAs(other: BannerContent): Boolean =
    this != null && identity == other.identity && broken == other.broken

@Composable
fun rememberBannerVisibility(): BannerVisibility = remember { BannerVisibility() }

fun padsStatusBarTag(tag: String): String = tag + PADS_STATUS_BAR_SUFFIX
