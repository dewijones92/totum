package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import java.io.File

internal class DownloadNotes(private val file: File?) {
    private val heights = mutableMapOf<String, Int>()
    private val resumes = mutableMapOf<String, Int>()
    private val automatic = mutableSetOf<String>()
    private val wifiOnly = mutableSetOf<String>()
    private val cancelled = mutableSetOf<String>()
    private val upgrades = mutableMapOf<String, Boolean>()

    init {
        runCatching {
            file?.takeIf { it.exists() }?.readLines()?.forEach { line ->
                val parts = line.split('\t')
                val value = parts.getOrNull(2)?.toIntOrNull() ?: return@forEach
                when (parts[0]) {
                    HEIGHT -> heights[parts[1]] = value
                    RESUMES -> resumes[parts[1]] = value
                    AUTOMATIC -> automatic += parts[1]
                    WIFI_ONLY -> wifiOnly += parts[1]
                    CANCELLED -> cancelled += parts[1]
                    UPGRADE -> upgrades[parts[1]] = value == SOUND_ONLY
                }
            }
        }.onFailure { Diag.warn("download", "download notes unreadable, starting afresh: $it") }
    }

    @Synchronized
    fun height(id: MediaItemId): Int? = heights[id.value]

    @Synchronized
    fun asked(id: MediaItemId, maxHeight: Int?) {
        if (maxHeight == null) heights.remove(id.value) else heights[id.value] = maxHeight
        save()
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
        if (automaticChanged || wifiOnlyChanged) save()
    }

    @Synchronized
    fun cancelledIds(): Set<MediaItemId> = cancelled.mapTo(HashSet(), ::MediaItemId)

    @Synchronized
    fun cancelledNow(id: MediaItemId) {
        if (cancelled.add(id.value)) save()
    }

    @Synchronized
    fun askedAgain(ids: Collection<MediaItemId>) {
        if (cancelled.removeAll(ids.mapTo(HashSet()) { it.value })) save()
    }

    @Synchronized
    fun upgradeIds(): Set<MediaItemId> = upgrades.keys.mapTo(HashSet(), ::MediaItemId)

    @Synchronized
    fun upgradeSoundOnly(id: MediaItemId): Boolean? = upgrades[id.value]

    @Synchronized
    fun upgradeAsked(id: MediaItemId, audioOnly: Boolean) {
        if (upgrades.put(id.value, audioOnly) != audioOnly) save()
    }

    @Synchronized
    fun upgradeEnded(id: MediaItemId) {
        if (upgrades.remove(id.value) != null) save()
    }

    @Synchronized
    fun resumedOnceMore(id: MediaItemId): Int = (resumes.getOrDefault(id.value, 0) + 1).also {
        resumes[id.value] = it
        save()
    }

    @Synchronized
    fun madeProgress(id: MediaItemId) {
        if (resumes.remove(id.value) != null) save()
    }

    @Synchronized
    fun forget(id: MediaItemId) {
        val hadHeight = heights.remove(id.value) != null
        val hadResumes = resumes.remove(id.value) != null
        val hadOrigin = automatic.remove(id.value) or wifiOnly.remove(id.value) or cancelled.remove(id.value)
        val hadUpgrade = upgrades.remove(id.value) != null
        if (hadHeight || hadResumes || hadOrigin || hadUpgrade) save()
    }

    private fun save() {
        val target = file ?: return
        runCatching {
            target.parentFile?.mkdirs()
            target.writeText(
                heights.entries.joinToString("") { (id, h) -> "$HEIGHT\t$id\t$h\n" } +
                    resumes.entries.joinToString("") { (id, n) -> "$RESUMES\t$id\t$n\n" } +
                    automatic.joinToString("") { id -> "$AUTOMATIC\t$id\t1\n" } +
                    wifiOnly.joinToString("") { id -> "$WIFI_ONLY\t$id\t1\n" } +
                    cancelled.joinToString("") { id -> "$CANCELLED\t$id\t1\n" } +
                    upgrades.entries.joinToString("") { (id, sound) ->
                        "$UPGRADE\t$id\t${if (sound) SOUND_ONLY else WITH_PICTURE}\n"
                    },
            )
        }.onFailure { Diag.warn("download", "download notes not saved: $it") }
    }

    private companion object {
        const val HEIGHT = "height"
        const val RESUMES = "resumes"
        const val AUTOMATIC = "automatic"
        const val WIFI_ONLY = "wifionly"
        const val CANCELLED = "cancelled"
        const val UPGRADE = "upgrade"
        const val SOUND_ONLY = 1
        const val WITH_PICTURE = 0
    }
}
