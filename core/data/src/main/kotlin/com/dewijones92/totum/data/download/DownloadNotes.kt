package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.CoroutineScope
import java.io.File
import kotlin.coroutines.CoroutineContext

/** Read at once, as decisions need it. A change is known at once too, and [onDisk] a moment later (ADR 346). */
internal class DownloadNotes(file: File, scope: CoroutineScope, disk: CoroutineContext) {
    private val heights = mutableMapOf<String, AskedHeight>()
    private val automatic = mutableSetOf<String>()
    private val wifiOnly = mutableSetOf<String>()
    private val noFilm = mutableSetOf<String>()
    private val cancelled = mutableSetOf<String>()
    private val upgrades = mutableMapOf<String, Boolean>()

    val onDisk = NotesOnDisk(file, scope, disk, ::text)
    val failedUpgrades = FailedUpgrades(onDisk::changed)
    val restarts = FruitlessRestarts(onDisk::changed)

    init {
        runCatching {
            file.takeIf { it.exists() }?.readLines()?.forEach { line ->
                val parts = line.split('\t')
                val value = parts.getOrNull(2)?.toIntOrNull() ?: return@forEach
                when (parts[0]) {
                    HEIGHT -> heights[parts[1]] = AskedHeight(value, firm = parts.getOrNull(FIRM_AT) == FIRM)
                    FruitlessRestarts.MARK -> restarts.read(parts[1], value)
                    AUTOMATIC -> automatic += parts[1]
                    WIFI_ONLY -> wifiOnly += parts[1]
                    NO_FILM -> noFilm += parts[1]
                    CANCELLED -> cancelled += parts[1]
                    UPGRADE -> upgrades[parts[1]] = value == SOUND_ONLY
                    FailedUpgrades.MARK -> failedUpgrades.read(parts)
                }
            }
        }.onFailure { Diag.warn("download", "download notes unreadable, starting afresh: $it") }
    }

    @Synchronized
    fun height(id: MediaItemId): AskedHeight? = heights[id.value]

    @Synchronized
    fun asked(id: MediaItemId, height: AskedHeight?) {
        if (height == null) heights.remove(id.value) else heights[id.value] = height
        onDisk.changed()
    }

    @Synchronized
    fun originOf(id: MediaItemId): DownloadOrigin = when {
        id.value in wifiOnly -> DownloadOrigin.WIFI_ONLY
        id.value in automatic -> DownloadOrigin.AUTOMATIC
        else -> DownloadOrigin.HAND
    }

    @Synchronized
    fun origin(id: MediaItemId, origin: DownloadOrigin) {
        val automaticChanged = if (origin == DownloadOrigin.AUTOMATIC) {
            automatic.add(
                id.value
            )
        } else {
            automatic.remove(id.value)
        }
        val wifiOnlyChanged = if (origin == DownloadOrigin.WIFI_ONLY) {
            wifiOnly.add(
                id.value
            )
        } else {
            wifiOnly.remove(id.value)
        }
        if (automaticChanged || wifiOnlyChanged) onDisk.changed()
    }

    /** Whether a film far too big for its sound is stopped: until a person asks for this one item by itself. */
    @Synchronized
    fun stopsAtAFilm(id: MediaItemId): Boolean = id.value in noFilm || id.value in automatic

    @Synchronized
    fun stopAtAFilm(id: MediaItemId, stop: Boolean) {
        if (if (stop) noFilm.add(id.value) else noFilm.remove(id.value)) onDisk.changed()
    }

    @Synchronized
    fun cancelledIds(): Set<MediaItemId> = cancelled.mapTo(HashSet(), ::MediaItemId)

    @Synchronized
    fun cancelledNow(id: MediaItemId) {
        if (cancelled.add(id.value)) onDisk.changed()
    }

    @Synchronized
    fun askedAgain(ids: Collection<MediaItemId>) {
        if (cancelled.removeAll(ids.mapTo(HashSet()) { it.value })) onDisk.changed()
    }

    @Synchronized
    fun upgradeIds(): Set<MediaItemId> = upgrades.keys.mapTo(HashSet(), ::MediaItemId)

    @Synchronized
    fun upgradeSoundOnly(id: MediaItemId): Boolean? = upgrades[id.value]

    @Synchronized
    fun upgrade(id: MediaItemId, soundOnly: Boolean?) {
        val before = if (soundOnly == null) upgrades.remove(id.value) else upgrades.put(id.value, soundOnly)
        if (before != soundOnly) onDisk.changed()
    }

    @Synchronized
    fun forget(id: MediaItemId) {
        val hadHeight = heights.remove(id.value) != null
        val hadOrigin = automatic.remove(id.value) or wifiOnly.remove(id.value) or cancelled.remove(id.value)
        val hadNote = hadOrigin or noFilm.remove(id.value) or (upgrades.remove(id.value) != null)
        failedUpgrades.remove(id)
        restarts.forget(id)
        if (hadHeight || hadNote) onDisk.changed()
    }

    @Synchronized
    private fun text(): String =
        heights.entries.joinToString("") { (id, h) -> "$HEIGHT\t$id\t${h.most}${if (h.firm) "\t$FIRM" else ""}\n" } +
            restarts.lines() +
            automatic.joinToString("") { id -> "$AUTOMATIC\t$id\t1\n" } +
            wifiOnly.joinToString("") { id -> "$WIFI_ONLY\t$id\t1\n" } +
            noFilm.joinToString("") { id -> "$NO_FILM\t$id\t1\n" } +
            cancelled.joinToString("") { id -> "$CANCELLED\t$id\t1\n" } +
            upgrades.entries.joinToString("") { (id, sound) ->
                "$UPGRADE\t$id\t${if (sound) SOUND_ONLY else WITH_PICTURE}\n"
            } +
            failedUpgrades.lines()

    private companion object {
        const val HEIGHT = "height"
        const val FIRM = "firm"
        const val FIRM_AT = 3
        const val AUTOMATIC = "automatic"
        const val WIFI_ONLY = "wifionly"
        const val NO_FILM = "nofilm"
        const val CANCELLED = "cancelled"
        const val UPGRADE = "upgrade"
        const val SOUND_ONLY = 1
        const val WITH_PICTURE = 0
    }
}
