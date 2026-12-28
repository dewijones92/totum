package com.dewijones92.totum.tell

import android.content.Context
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Takes back what was offered and can no longer be done: an Undo about a group that is deleted itself. */
fun interface Withdraws {
    /** Every offer [about] this one thing goes, and no other. What failed stays told. */
    fun withdraw(about: String, why: String)
}

/**
 * The one way the app tells something in passing, from any thread and whether or not one of its pages is open: on the
 * bar of the page in front, which shows every word, or as a toast where no page can show it. [MessageBoard] has the
 * rules; this gives them a clock.
 */
class Teller(
    private val scope: CoroutineScope,
    private val toast: (String) -> Unit,
    readingMs: (Message) -> Long = ::readingTimeMs,
    rest: (tags: List<String>) -> String = { "⚠️ +${it.size}" },
    private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MS },
) : Withdraws {
    private val board = MessageBoard(readingMs, rest) { Diag.log("tell", "dewidebug $it") }
    private val onTheBar = MutableStateFlow<Shown?>(null)
    private var lookingAgain: Job? = null

    val showing: StateFlow<Shown?> = onTheBar.asStateFlow()

    fun tell(message: Message) = change { board.tell(message, it) }

    fun wentWell(words: String, tag: String) = tell(Message.Plain(words, tag))

    fun failed(words: String, tag: String) = tell(Message.Failure(words, tag))

    fun enter(place: MessagePlace) = change { board.enter(place) }

    fun leave(place: MessagePlace) = change { board.leave(place, it) }

    fun focus(place: MessagePlace, has: Boolean) = change { board.focus(place, has, it) }

    fun putAway(shown: Shown) {
        change { board.end(shown.id, "put away by hand") }
    }

    /** Runs what the button does once, however often it is tapped, and not at all when the message is already gone. */
    fun buttonTapped(shown: Shown) {
        if (change { board.end(shown.id, "its button was tapped") }) shown.message.button?.onTap?.invoke()
    }

    fun secondaryButtonTapped(shown: Shown) {
        if (change { board.end(shown.id, "its secondary button was tapped") }) {
            shown.message.secondaryButton?.onTap?.invoke()
        }
    }

    override fun withdraw(about: String, why: String) =
        change { board.takeBack(why) { it.answersATap && it.about == about } }

    /** Nothing shown, nothing waiting: for a test, which must not find the messages of the one before it. */
    fun forget() = change { board.takeBack("forgotten") { true } }

    @Synchronized
    private fun <T> change(what: (Long) -> T): T {
        val now = nowMs()
        val result = what(now)
        val look = board.look(now)
        onTheBar.value = look.showing
        if (look.toasts.isNotEmpty()) scope.launch { look.toasts.forEach { toast(it.words) } }
        lookingAgain?.cancel()
        lookingAgain = look.again?.let { ms ->
            scope.launch {
                delay(ms)
                change {}
            }
        }
        return result
    }

    companion object {
        /** The tag of a failed play, which the line for the rest of many failures calls by its name. */
        const val PLAY_TAG = "play"

        private const val NANOS_PER_MS = 1_000_000L

        /** [scope] must run on the main thread, where Android wants its toasts made. */
        fun onThePhone(context: Context, scope: CoroutineScope): Teller {
            val app = context.applicationContext
            return Teller(
                scope = scope,
                toast = { Toast.makeText(app, it, Toast.LENGTH_LONG).show() },
                readingMs = { app.longerIfAskedFor(it) },
                rest = { app.theRestOfTheFailures(it) },
            )
        }

        /** Android's own setting for people who need more time to read, or to reach a button. */
        private fun Context.longerIfAskedFor(message: Message): Long {
            val reading = readingTimeMs(message)
            val asked = getSystemService(AccessibilityManager::class.java) ?: return reading
            val controls = if (!message.hasButtons) 0 else AccessibilityManager.FLAG_CONTENT_CONTROLS
            return asked.getRecommendedTimeoutMillis(
                reading.toInt(),
                AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_ICONS or controls,
            ).toLong()
        }
    }
}

/** One line for the failures with these [tags], short enough for a toast. */
internal fun Context.theRestOfTheFailures(tags: List<String>): String = resources.getQuantityString(
    if (tags.all { it == Teller.PLAY_TAG }) R.plurals.failures_more_plays else R.plurals.failures_more,
    tags.size,
    tags.size,
)
