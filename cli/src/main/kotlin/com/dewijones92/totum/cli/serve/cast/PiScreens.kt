package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.Screen
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.ScreenListeners
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal abstract class PiScreens(
    val link: ScreenLink,
    val listeners: ScreenListeners,
    private val tag: String,
    private val called: String,
) {
    @Volatile
    var onChanged: () -> Unit = {}

    init {
        link.onReport = listeners::report
        link.onSeek = listeners::seek
        link.onScreensChanged = { present ->
            Diag.log(tag, "$called now: ${present.joinToString { "${it.name} (${it.id})" }.ifEmpty { "none" }}")
            seen(present)
            onChanged()
        }
    }

    protected open fun seen(present: List<Screen>) = Unit

    fun present(): List<Screen> = link.present()

    fun screenOf(id: String): Screen? = link.screen(id)

    fun keepWatching(scope: CoroutineScope, changed: () -> Unit) {
        onChanged = changed
        scope.launch {
            while (true) {
                delay(ScreenListeners.SWEEP_MS)
                sweep()
            }
        }
    }

    open fun sweep() = listeners.sweep()
}

internal fun <T> List<T>.toldApart(name: (T) -> String, id: (T) -> String): List<Pair<T, String>> {
    val clashes = groupingBy(name).eachCount()
    return map { one ->
        val clash = clashes.getValue(name(one)) > 1
        one to if (clash) "${name(one)} ·${id(one).takeLast(SUFFIX)}" else name(one)
    }
}

private const val SUFFIX = 4
