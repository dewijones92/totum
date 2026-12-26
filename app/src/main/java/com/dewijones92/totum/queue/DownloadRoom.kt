package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.BYTES_PER_GB
import com.dewijones92.totum.domain.formatBytes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

data class DownloadRoom(val freeBytes: Long?, val floorBytes: Long = FLOOR_BYTES) {
    val short: Boolean get() = freeBytes != null && freeBytes < floorBytes

    val freeText: String get() = freeBytes?.let(::formatBytes) ?: "unknown"

    val floorText: String get() = formatBytes(floorBytes)

    fun describe(): String = "free=$freeText (${freeBytes ?: "unreadable"} bytes) floor=$floorText ($floorBytes bytes)"

    companion object {
        const val FLOOR_BYTES = 2 * BYTES_PER_GB
        const val CHECK_EVERY_MS = 60_000L

        fun watch(
            read: () -> Long?,
            everyMs: Long = CHECK_EVERY_MS,
            floorBytes: Long = FLOOR_BYTES,
        ): Flow<DownloadRoom> = flow {
            while (true) {
                emit(DownloadRoom(read(), floorBytes))
                delay(everyMs)
            }
        }.distinctUntilChanged { before, after -> before.short == after.short && before.freeText == after.freeText }

        fun pausedWhile(room: Flow<DownloadRoom>, automaticOn: Flow<Boolean>): Flow<DownloadRoom?> =
            combine(room, automaticOn) { now, on -> now.takeIf { on && it.short } }.distinctUntilChanged()
    }
}
