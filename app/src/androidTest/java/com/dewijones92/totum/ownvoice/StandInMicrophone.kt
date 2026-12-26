package com.dewijones92.totum.ownvoice

import com.dewijones92.totum.kids.OwnTake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

class StandInMicrophone : Microphone {
    override var allowed: Boolean = true

    override suspend fun listen(enough: () -> Boolean): Heard = withContext(Dispatchers.IO) {
        while (!enough()) delay(POLL_MS)
        Heard.Sound(aMadeUpTone())
    }

    companion object {
        private const val POLL_MS = 10L
        private const val HALF_A_SECOND = OwnTake.RATE / 2
        private const val LOUD = 6_000
        private const val HZ = 440

        fun aMadeUpTone(): ShortArray = ShortArray(HALF_A_SECOND * 3) {
            val sounds = it / HALF_A_SECOND == 1
            if (sounds) (LOUD * sin(2 * PI * HZ * it / OwnTake.RATE)).toInt().toShort() else 0
        }

        fun aMadeUpWord(): ByteArray = OwnTake.asWav(checkNotNull(OwnTake.tidied(aMadeUpTone())))
    }
}
