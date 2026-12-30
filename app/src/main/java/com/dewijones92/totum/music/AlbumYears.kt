package com.dewijones92.totum.music

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.IdValueFile
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class AlbumYears(
    private val catalogue: YouTubeMusicCatalogue,
    private val scope: CoroutineScope,
    file: File?,
) {
    private val kept = IdValueFile(file, "album years", "music") { it }
    private val mutableKnown = MutableStateFlow(kept.load())
    val known: StateFlow<Map<String, String>> = mutableKnown.asStateFlow()
    private val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val lanes = Semaphore(LANES)

    fun yearOf(albumId: String): String? = known.value[albumId]?.ifEmpty { null }

    fun want(albumId: String) {
        if (albumId in known.value || !asked.add(albumId)) return
        scope.launch(PoliteGate.background()) {
            lanes.withPermit {
                when (val result = catalogue.album(albumId)) {
                    is MusicResult.Success -> {
                        val year = result.value.year?.trim().orEmpty()
                        Diag.log(
                            "music",
                            "album $albumId \"${result.value.title}\" is from ${year.ifEmpty { "no stated year" }}"
                        )
                        mutableKnown.update { it + (albumId to year) }
                        withContext(Dispatchers.IO) { kept.save { known.value } }
                    }
                    is MusicResult.Failure -> {
                        asked.remove(albumId)
                        Diag.warn("music", "album $albumId year not found: ${result.detail}")
                    }
                }
            }
        }
    }

    private companion object {
        const val LANES = 2
    }
}
