package com.dewijones92.totum.music

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.radio.RecentlyHeard
import com.dewijones92.totum.stats.StatEvent

class HeardSongs(private val listens: suspend () -> List<StatEvent>) {

    @Suppress("TooGenericExceptionCaught")
    suspend fun read(): RecentlyHeard = try {
        RecentlyHeard.from(listens())
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Diag.warn("radio", "dewidebug radio: the listening log could not be read, so no song rests", failure)
        RecentlyHeard.NOTHING
    }
}
