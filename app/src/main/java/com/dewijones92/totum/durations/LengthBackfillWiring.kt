package com.dewijones92.totum.durations

import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.lengthWatchUrl
import com.dewijones92.totum.video.LengthCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration

fun lengthBackfillOf(
    c: AppContainer,
    filesDir: File,
    unmetered: () -> Boolean,
    scope: CoroutineScope,
): LengthBackfill = LengthBackfill(
    lengths = VideoLengths(File(filesDir, "video_lengths.json"), ask = { item -> askLength(c, item) }),
    free = { item -> freeLength(c, item) },
    unmetered = unmetered,
    onLearned = { item ->
        withContext(Dispatchers.Main) {
            c.playbackQueue.adoptFacts(item)
            c.downloadManager.learnFacts(item)
        }
    },
    scope = scope,
)

private suspend fun askLength(c: AppContainer, item: MediaItem): LengthCheck {
    val watch = item.lengthWatchUrl ?: return LengthCheck.SaysNone("not a YouTube video")
    return c.videoResolver.lengthCheck(watch)
}

internal suspend fun freeLength(c: AppContainer, item: MediaItem): Duration? {
    val watch = item.lengthWatchUrl ?: return null
    return withContext(Dispatchers.IO) { c.videoResolver.knownLength(watch) }
}
