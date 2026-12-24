package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.domain.offersDownloadChoice
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.DownloadPlace
import com.dewijones92.totum.video.PictureLimit
import com.dewijones92.totum.video.VideoQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

class DownloadChooser(
    private val prefs: AppPreferences,
    private val downloads: DownloadManager,
    private val scope: CoroutineScope,
    private val home: HomeDownloads? = null,
    private val metered: () -> Boolean = { false },
    private val knownQualities: (MediaItem) -> List<VideoQuality> = { emptyList() },
    private val limitOf: (MediaItem) -> PictureLimit? = { null },
) {
    data class Ask(
        val item: MediaItem,
        val pillar: MediaKind,
        val videoOnly: Boolean,
        val askWhat: Boolean = true,
        val askWhere: Boolean = false,
        val suggestedPlace: DownloadPlace = DownloadPlace.PHONE,
        val replacing: Boolean = false,
        val limit: PictureLimit? = null,
    )

    fun qualityFor(item: MediaItem, maxHeight: Int?): QualityLabel? {
        val ladder = knownQualities(item)
        val pick = ladder.firstOrNull { maxHeight == null || it.height <= maxHeight }
        Diag.log(
            TAG,
            "\"${item.title}\": the chooser's quality for ${maxHeight ?: "best"} is " +
                "${pick?.label ?: "unknown"} [ladder=${ladder.joinToString { it.label }.ifEmpty { "not held" }}]",
        )
        return pick?.let { QualityLabel.of(it.height, it.codec) }
    }

    val homeAvailable: Boolean get() = home?.available == true

    fun suggestedPlace(): DownloadPlace = prefs.settings.value.downloadPlace
        ?: if (homeAvailable && metered()) DownloadPlace.HOME else DownloadPlace.PHONE

    private val asking = MutableSharedFlow<Ask>(extraBufferCapacity = ASKS_HELD)
    val asks: SharedFlow<Ask> = asking.asSharedFlow()

    fun request(
        item: MediaItem,
        pillar: MediaKind = item.pillar,
        askAnyway: Boolean = false,
        videoOnly: Boolean = false,
    ) {
        val askWhere = homeAvailable && (askAnyway || prefs.settings.value.downloadPlace == null)
        val place = suggestedPlace()
        val limit = limitOf(item)?.takeIf { askWhere || place == DownloadPlace.PHONE }
        if (limit != null) Diag.log(TAG, "\"${item.title}\": asking first, its picture is beyond this device ($limit)")
        if (!item.offersDownloadChoice(pillar)) {
            val song = item.contentKind == MediaContentKind.MUSIC
            val fixed = DownloadChoice.Sound.takeIf { song }
            if (askWhere || limit != null) {
                Diag.log(
                    TAG,
                    "\"${item.title}\": no sound-or-video choice; asking " +
                        "(where=$askWhere suggested=$place beyondThisDevice=${limit != null})",
                )
                asking.tryEmit(
                    Ask(
                        item,
                        pillar,
                        videoOnly,
                        askWhat = false,
                        askWhere = askWhere,
                        suggestedPlace = place,
                        replacing = askAnyway,
                        limit = limit,
                    ),
                )
                return
            }
            Diag.log(
                TAG,
                "\"${item.title}\" has no sound-or-video choice; downloading " +
                    (if (song) "its sound, as every song is" else "the whole file") + " ${place.where()}",
            )
            start(item, fixed, place, replacing = askAnyway)
            return
        }
        val remembered = prefs.settings.value.downloadChoice?.takeIf { !videoOnly || it is DownloadChoice.Video }
        if (remembered != null && !askAnyway && !askWhere && limit == null) {
            Diag.log(TAG, "\"${item.title}\": the remembered choice ${remembered.stored} ${place.where()}; not asking")
            start(item, remembered, place)
            return
        }
        Diag.log(
            TAG,
            "\"${item.title}\": asking (askAnyway=$askAnyway videoOnly=$videoOnly askWhere=$askWhere " +
                "remembered=${prefs.settings.value.downloadChoice?.stored ?: "none"} suggested=$place)",
        )
        asking.tryEmit(
            Ask(
                item,
                pillar,
                videoOnly,
                askWhat = true,
                askWhere = askWhere,
                suggestedPlace = place,
                replacing = askAnyway,
                limit = limit,
            ),
        )
    }

    fun requestAllRemembered(items: List<MediaItem>): Boolean {
        val remembered = prefs.settings.value.downloadChoice ?: return false
        if (homeAvailable && prefs.settings.value.downloadPlace == null) return false
        Diag.log(TAG, "${items.size} selected: the remembered choice ${remembered.stored}; not asking")
        items.forEach { request(it) }
        return true
    }

    fun requestWithoutAsking(items: List<MediaItem>, from: String): Int {
        val place = suggestedPlace()
        items.forEach { item ->
            val (choice, why) = unaskedChoice(item)
            Diag.log(
                TAG,
                "\"${item.title}\" asked for from $from, where no dialog can be shown: " +
                    "$why ${place.where()}; not asking, beyondThisDevice=${limitOf(item) ?: "no"}",
            )
            start(item, choice, place)
        }
        return items.size
    }

    private fun unaskedChoice(item: MediaItem): Pair<DownloadChoice?, String> {
        val song = item.contentKind == MediaContentKind.MUSIC
        if (!item.offersDownloadChoice(item.pillar)) {
            return if (song) {
                DownloadChoice.Sound to "no sound-or-video choice, a song's sound"
            } else {
                null to "no sound-or-video choice, the whole file"
            }
        }
        val remembered = prefs.settings.value.downloadChoice
        return if (remembered != null) {
            remembered to "the remembered choice ${remembered.stored}"
        } else {
            DownloadChoice.Sound to "no choice remembered, so the sound (the cheap default the queue also uses)"
        }
    }

    fun choose(ask: Ask, choice: DownloadChoice?, place: DownloadPlace, remember: Boolean) {
        if (remember) {
            if (ask.askWhat && choice != null) prefs.setDownloadChoice(choice)
            if (ask.askWhere) prefs.setDownloadPlace(place)
        }
        Diag.log(
            TAG,
            "\"${ask.item.title}\": chose ${choice?.stored ?: "the whole file"} ${place.where()}" +
                if (remember) ", remembered" else "",
        )
        val song = ask.item.contentKind == MediaContentKind.MUSIC
        start(ask.item, choice ?: DownloadChoice.Sound.takeIf { song }, place, ask.replacing)
    }

    private fun start(item: MediaItem, choice: DownloadChoice?, place: DownloadPlace, replacing: Boolean = false) {
        val atHome = home?.takeIf { place == DownloadPlace.HOME && it.available }
        if (atHome != null) {
            atHome.start(item.asPlayable(), choice)
            return
        }
        val audioOnly = choice == DownloadChoice.Sound
        val maxHeight = (choice as? DownloadChoice.Video)?.maxHeight
        scope.launch {
            if (replacing) {
                Diag.log(
                    TAG,
                    "\"${item.title}\": asked for again on purpose; replacing the copy held (audioOnly=$audioOnly)"
                )
                downloads.replace(item.asPlayable(), audioOnly = audioOnly, maxHeight = maxHeight)
            } else {
                downloads.download(item, audioOnly = audioOnly, maxHeight = maxHeight)
            }
        }
    }

    private fun DownloadPlace.where(): String = if (this == DownloadPlace.HOME) "at home" else "on the phone"

    private companion object {
        const val TAG = "download"
        const val ASKS_HELD = 8
    }
}
