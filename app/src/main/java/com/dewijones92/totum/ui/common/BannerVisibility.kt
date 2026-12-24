package com.dewijones92.totum.ui.common

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

const val WARNING_BANNER_VISIBLE_MS = 5_000L

const val PADS_STATUS_BAR_SUFFIX = "-pads-status-bar"

@JvmInline
value class BannerIdentity(val problems: Set<String>) {
    val name: String get() = problems.sorted().joinToString("+")

    fun brings(over: BannerIdentity): Boolean = !over.problems.containsAll(problems)
}

data class BannerContent(
    val identity: BannerIdentity,
    val title: String,
    val lines: List<String>,
    val broken: Boolean = false,
)

enum class BannerCover(val label: String) {
    NONE("no"),
    SHELL("player-or-page"),
    BACKGROUND("app-in-background"),
}

enum class BannerAppearance(val hides: Boolean) {
    FIRST(true),
    CHANGED(true),
    FEWER(true),
    RESTARTED(true),
    STILL_HIDDEN(false),
    BROKEN(false),
}

class BannerVisibility(
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val elapsedClock: () -> Long = SystemClock::elapsedRealtime,
    private val log: (String) -> Unit = { Diag.log(LOG_TAG, it) },
    private val formatTime: (Long) -> String = Breadcrumbs::formatTime,
) {
    private val hidden = mutableStateMapOf<String, BannerIdentity>()
    private val leaving = mutableStateMapOf<String, Boolean>()
    private val endings = mutableStateMapOf<String, Int>()
    private val lastSeen = HashMap<String, BannerContent>()
    private val rewordings = HashMap<String, Int>()
    private val counting = HashMap<String, Counting>()

    /** How often each banner's problem has ended: a new count starts its watch again. */
    val ends: Map<String, Int> get() = endings

    fun isHidden(tag: String, content: BannerContent): Boolean {
        val hid = hidden[tag] ?: return false
        return !content.broken && !content.identity.brings(hid)
    }

    fun isUp(tag: String, content: BannerContent?): Boolean = content != null && !isHidden(tag, content)

    fun holdsTheTop(tag: String, content: BannerContent?): Boolean =
        isUp(tag, content) || (content != null && leaving[tag] == true)

    fun exitFinished(tag: String) {
        leaving.remove(tag)
    }

    fun appeared(tag: String, content: BannerContent, cover: BannerCover = BannerCover.NONE): BannerAppearance {
        val before = lastSeen.put(tag, content)
        val appearance = when {
            content.broken -> BannerAppearance.BROKEN
            isHidden(tag, content) -> BannerAppearance.STILL_HIDDEN
            before == null -> BannerAppearance.FIRST
            before.broken -> BannerAppearance.CHANGED
            before.identity == content.identity -> BannerAppearance.RESTARTED
            !content.identity.brings(before.identity) -> BannerAppearance.FEWER
            else -> BannerAppearance.CHANGED
        }
        if (appearance != BannerAppearance.STILL_HIDDEN) {
            hidden.remove(tag)
            leaving.remove(tag)
            rewordings.remove(tag)
        }
        if (appearance.hides) {
            counting[tag] = Counting(cover, seen = cover == BannerCover.NONE)
        } else {
            counting.remove(tag)
        }
        val time = formatTime(wallClock())
        val reason = reasonFor(appearance, before, content.identity, hidden[tag])
        say(tag, content, reason, stateFor(appearance, time, cover), cover)
        countAppearance(appearance)
        return appearance
    }

    fun reworded(tag: String, content: BannerContent) {
        val before = lastSeen[tag] ?: return
        if (!before.isSameProblemAs(content) || before == content) return
        lastSeen[tag] = content
        val count = (rewordings[tag] ?: 0) + 1
        rewordings[tag] = count
        Vitals.add("banner.rewordings")
        val now = formatTime(wallClock())
        val counted = counting[tag]
        val (reason, state) = when {
            content.broken ->
                "same problem, new wording (rewording $count), stays up: broken" to
                    "up, reworded at $now, stays up while the problem lasts"
            isHidden(tag, content) ->
                "kept hidden: same problem, new wording (rewording $count since it showed)" to
                    "hidden: reworded at $now, the same problem, stays hidden"
            counted != null && !counted.seen ->
                "same problem, new wording while covered (rewording $count): not yet seen, its $SECONDS s wait" to
                    "shown but covered: not yet seen, reworded at $now, its $SECONDS s start when it is on screen"
            counted != null && counted.cover != BannerCover.NONE ->
                "same problem, new wording while covered (rewording $count): its countdown stays paused" to
                    "shown but covered, reworded at $now, its countdown waits until it is on screen"
            else ->
                "same problem, new wording while up (rewording $count): the text updates, its $SECONDS s go on" to
                    "shown, reworded at $now, hides after $SECONDS s on screen"
        }
        keepState(tag, content, state, counted?.cover)
        if (count == 1 || count % REWORDED_LOG_EVERY == 0) say(tag, content, reason, state, counted?.cover)
    }

    fun hideAfterTimeout(tag: String, content: BannerContent, cover: BannerCover = BannerCover.NONE) {
        val now = lastSeen[tag]?.takeIf { it.isSameProblemAs(content) } ?: return
        if (content.broken) return
        hidden[tag] = content.identity
        leaving[tag] = true
        counting.remove(tag)
        val time = formatTime(wallClock())
        val state = "hidden at $time after $SECONDS s on screen, still up"
        say(tag, now, "hidden after $SECONDS s on screen", state, cover)
        Vitals.add("banner.warningsHiddenAfterTimeout")
    }

    fun gone(tag: String, inPictureInPicture: Boolean = false) {
        val content = lastSeen.remove(tag) ?: return
        endings[tag] = (endings[tag] ?: 0) + 1
        rewordings.remove(tag)
        leaving.remove(tag)
        val neverSeen = counting.remove(tag)?.seen == false
        val wasHidden = hidden.remove(tag) != null
        val how = when {
            neverSeen -> "its problem ended before it was ever on screen"
            inPictureInPicture && wasHidden -> "its problem ended during picture-in-picture, after it had hidden"
            inPictureInPicture -> "its problem ended during picture-in-picture, before it had hidden"
            wasHidden -> "its problem ended, after it had hidden"
            else -> "its problem ended while it showed"
        }
        say(tag, content, "gone: $how", "not up, ended at ${formatTime(wallClock())} ($how)")
    }

    suspend fun watch(tag: String, content: BannerContent?, cover: StateFlow<BannerCover> = NEVER_COVERED) {
        if (content == null) {
            gone(tag)
            return
        }
        if (appeared(tag, content, cover.value).hides) {
            countDownOnScreen(tag, content, cover)
            hideAfterTimeout(tag, content, cover.value)
        }
    }

    private suspend fun countDownOnScreen(tag: String, content: BannerContent, cover: StateFlow<BannerCover>) {
        var left = WARNING_BANNER_VISIBLE_MS
        while (left > 0) {
            if (cover.value != BannerCover.NONE) {
                cover.first { it == BannerCover.NONE }
                // Its problem ended while it was covered, and that has been recorded: nothing is left to count.
                if (!lastSeen[tag].isSameProblemAs(content)) return
                val time = formatTime(wallClock())
                val seen = counting[tag]?.seen == true
                counting[tag] = Counting(BannerCover.NONE, seen = true)
                val (reason, state) = if (seen) {
                    "countdown resumes: on screen again, $left ms of its $SECONDS s left" to
                        "shown, on screen again since $time, hides in $left ms"
                } else {
                    "first on screen: its $SECONDS s start now" to "shown, first on screen at $time, hides in $left ms"
                }
                say(tag, lastSeen[tag] ?: content, reason, state, BannerCover.NONE)
            }
            val started = elapsedClock()
            val coveredBy = withTimeoutOrNull(left) { cover.first { it != BannerCover.NONE } } ?: return
            left -= (elapsedClock() - started).coerceAtLeast(0)
            if (left > 0) {
                counting[tag] = Counting(coveredBy, seen = true)
                val time = formatTime(wallClock())
                say(
                    tag,
                    lastSeen[tag] ?: content,
                    "countdown paused: covered, $left ms of its $SECONDS s left",
                    "shown but covered since $time, $left ms of its $SECONDS s left",
                    coveredBy,
                )
            }
        }
    }

    private fun say(tag: String, content: BannerContent, reason: String, state: String, cover: BannerCover? = null) {
        val words = "\"${content.title}\" " + content.lines.joinToString(" | ")
        log("dewidebug banner $tag: $reason ${facts(content, cover)} $words")
        keepState(tag, content, state, cover)
    }

    private fun keepState(tag: String, content: BannerContent, state: String, cover: BannerCover?) {
        Vitals.set("banner.$tag", "$state ${facts(content, cover)} \"${content.title}\"")
    }

    private fun reasonFor(
        appearance: BannerAppearance,
        before: BannerContent?,
        now: BannerIdentity,
        hid: BannerIdentity?,
    ): String =
        when (appearance) {
            BannerAppearance.FIRST -> "shown: a warning, it hides after $SECONDS s on screen"
            BannerAppearance.CHANGED ->
                "shown again: a new problem (was ${before?.identity?.name} broken=${before?.broken}), " +
                    "a warning, it hides after $SECONDS s on screen"
            BannerAppearance.FEWER ->
                "shown: a problem went away while it showed (was ${before?.identity?.name}), " +
                    "its $SECONDS s on screen start again"
            BannerAppearance.RESTARTED ->
                "shown again: the banners left the screen before it hid, so its $SECONDS s start again"
            BannerAppearance.STILL_HIDDEN ->
                if (now == hid) {
                    "kept hidden: the same problems already hid after $SECONDS s"
                } else {
                    "kept hidden: no new problem (the set that hid was ${hid?.name})"
                }
            BannerAppearance.BROKEN -> "kept: broken, it stays up as long as the problem lasts"
        }

    private fun stateFor(appearance: BannerAppearance, time: String, cover: BannerCover): String = when {
        appearance == BannerAppearance.STILL_HIDDEN -> "hidden: seen again at $time with no new problem, stays hidden"
        appearance == BannerAppearance.BROKEN -> "up since $time, stays up while the problem lasts"
        cover != BannerCover.NONE ->
            "shown at $time but covered: not yet seen, its $SECONDS s start when it is on screen"
        else -> "shown at $time, hides after $SECONDS s on screen"
    }

    private companion object {
        const val LOG_TAG = "banner"
        const val SECONDS = WARNING_BANNER_VISIBLE_MS / 1000
        const val REWORDED_LOG_EVERY = 20
        val NEVER_COVERED: StateFlow<BannerCover> = MutableStateFlow(BannerCover.NONE).asStateFlow()
    }
}

private fun countAppearance(appearance: BannerAppearance) {
    when (appearance) {
        BannerAppearance.BROKEN -> Vitals.add("banner.brokenShown")
        BannerAppearance.RESTARTED -> Vitals.add("banner.warningsRestarted")
        BannerAppearance.FIRST, BannerAppearance.CHANGED -> Vitals.add("banner.warningsShown")
        BannerAppearance.STILL_HIDDEN, BannerAppearance.FEWER -> Unit
    }
}

private class Counting(val cover: BannerCover, val seen: Boolean)

private fun facts(content: BannerContent, cover: BannerCover?): String =
    "[problems=${content.identity.name} broken=${content.broken}" + (cover?.let { " covered=${it.label}" } ?: "") + "]"

private fun BannerContent?.isSameProblemAs(other: BannerContent): Boolean =
    this != null && identity == other.identity && broken == other.broken

fun bannerCoverOf(shellCovered: Boolean, app: Lifecycle.State): BannerCover = when {
    shellCovered -> BannerCover.SHELL
    !app.isAtLeast(Lifecycle.State.STARTED) -> BannerCover.BACKGROUND
    else -> BannerCover.NONE
}

fun MutableStateFlow<BannerCover>.followLifecycle(lifecycle: Lifecycle, shellCovered: () -> Boolean): () -> Unit {
    val observer = LifecycleEventObserver { _, event -> value = bannerCoverOf(shellCovered(), event.targetState) }
    lifecycle.addObserver(observer)
    return { lifecycle.removeObserver(observer) }
}

@Composable
fun rememberBannerVisibility(): BannerVisibility = remember { BannerVisibility() }

fun padsStatusBarTag(tag: String): String = tag + PADS_STATUS_BAR_SUFFIX
