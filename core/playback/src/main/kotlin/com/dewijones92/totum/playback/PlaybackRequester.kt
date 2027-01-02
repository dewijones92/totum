package com.dewijones92.totum.playback

import androidx.media3.common.Player

private const val FRAMES_NAMED = 8

private val SYSTEM_FRAME_PREFIXES = listOf(
    "dalvik.",
    "java.",
    "kotlin.",
    "jdk.",
    "sun.",
)

internal fun requestedFrom(vararg skipClassNames: String): String =
    formatRequesterStack(Thread.currentThread().stackTrace, *skipClassNames)

internal fun formatRequesterStack(frames: Array<StackTraceElement>, vararg skipClassNames: String): String {
    val afterVm = frames.dropWhile {
        it.className.startsWith("dalvik.") || it.className == Thread::class.java.name
    }
    val selfClass = afterVm.firstOrNull()?.className
    val skipped = buildList {
        selfClass?.let(::add)
        addAll(skipClassNames)
    }
    return afterVm
        .filterNot { frame ->
            SYSTEM_FRAME_PREFIXES.any { frame.className.startsWith(it) } ||
                skipped.any { skip -> frame.className == skip || frame.className.startsWith("$skip\$") }
        }
        .take(FRAMES_NAMED)
        .joinToString(" <- ") { "${it.className}.${it.methodName}:${it.lineNumber}" }
        .ifEmpty { "no app frame (a deferred call)" }
}

internal fun shouldPauseOnToggle(
    playWhenReady: Boolean,
    playbackState: Int,
    waitsHere: Boolean,
): Boolean = playWhenReady &&
    !waitsHere &&
    (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)
