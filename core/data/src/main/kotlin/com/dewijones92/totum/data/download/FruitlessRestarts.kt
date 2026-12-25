package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.MediaItemId
import java.util.concurrent.ConcurrentHashMap

internal class FruitlessRestarts(private val changed: () -> Unit) {
    private val counted = ConcurrentHashMap<String, Int>()
    private val yetToFetch = ConcurrentHashMap.newKeySet<String>()

    fun of(id: MediaItemId): Int = counted[id.value] ?: 0

    fun startedAgain(id: MediaItemId) {
        yetToFetch += id.value
    }

    fun beganToFetch(id: MediaItemId) {
        if (!yetToFetch.remove(id.value)) return
        counted[id.value] = of(id) + 1
        changed()
    }

    fun forget(id: MediaItemId) {
        yetToFetch -= id.value
        if (counted.remove(id.value) != null) changed()
    }

    fun read(id: String, count: Int) {
        counted[id] = count
    }

    fun lines(): String = counted.entries.joinToString("") { (id, count) -> "$MARK\t$id\t$count\n" }

    companion object {
        const val MARK = "resumes"
    }
}
