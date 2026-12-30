package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag

/**
 * One player, and more than one who can play on it. What was started last has it. What it took the place of rests where
 * it was, and starts there when it is told to play. Each numbers its own loads, so those from home are handed to the
 * player as numbers below zero, and nobody is told about the load of another.
 */
internal class TvFloor(private val player: TvPlayer, val lock: Any) {
    @Volatile private var holder: Seat? = null

    /** [onTakes] hears of each load, and whether the player was taken for it or was this seat's already. */
    fun seat(isHome: Boolean, onTakes: (isTaken: Boolean) -> Unit) = Seat(isHome, onTakes)

    /** The player for those without a seat here. What they load takes the place of what plays, too. */
    fun forOthers(): TvPlayer = object : TvPlayer by player {
        override fun load(load: TvLoad): Unit = synchronized(lock) {
            holder?.rest()
            holder = null
            player.load(load)
        }
    }

    inner class Seat(private val isHome: Boolean, private val onTakes: (isTaken: Boolean) -> Unit) : TvPlayer {
        @Volatile private var asked: TvLoad? = null

        @Volatile private var rests: TvPlayerNow? = null

        val holds: Boolean get() = holder === this

        val isPlaying: Boolean get() = holds && now().let { (it.playing || it.buffering) && it.failure == null }

        override var onChange: () -> Unit = {}

        override fun load(load: TvLoad) = take(load)

        override fun play(): Unit = synchronized(lock) {
            val from = rests
            val load = asked
            when {
                holds -> player.play()
                from == null || load == null -> Unit
                else -> take(load.copy(positionMs = from.positionMs, play = true))
            }
        }

        override fun pause() = ifItHolds { player.pause() }

        override fun seekTo(positionMs: Long): Unit = synchronized(lock) {
            rests = rests?.copy(positionMs = positionMs)
            if (holds) player.seekTo(positionMs)
        }

        override fun rate(rate: Float): Unit = synchronized(lock) {
            asked = asked?.copy(rate = rate)
            if (holds) player.rate(rate)
        }

        override fun volume(percent: Int) = player.volume(percent)

        override fun stop(): Unit = synchronized(lock) {
            asked = null
            rests = null
            if (holds) {
                holder = null
                player.stop()
            }
        }

        override fun now(): TvPlayerNow {
            val real = player.now()
            val load = asked
            val resting = rests
            return when {
                resting != null -> resting.copy(volumePercent = real.volumePercent)
                load == null || !holds -> TvPlayerNow(volumePercent = real.volumePercent)
                isHome == (real.load < 0) -> real.copy(load = own(real.load))
                else -> opening(load, real)
            }
        }

        override fun canPlay() = player.canPlay()

        fun rest(): Unit = synchronized(lock) {
            if (asked == null || !holds) return
            rests = now().copy(playing = false, buffering = false).also {
                Diag.log(TAG, "dewidebug load ${it.load} rests at ${it.positionMs}ms, home=$isHome")
            }
        }

        private fun take(load: TvLoad) {
            val isTaken = synchronized(lock) {
                val had = holds
                holder?.takeIf { it !== this }?.rest()
                asked = load
                rests = null
                holder = this
                player.load(load.copy(load = own(load.load)))
                !had
            }
            onTakes(isTaken)
        }

        private fun own(load: Long) = if (isHome) -load else load

        private fun opening(load: TvLoad, real: TvPlayerNow) = TvPlayerNow(
            load = load.load,
            positionMs = load.positionMs,
            playing = load.play,
            buffering = true,
            volumePercent = real.volumePercent,
        )

        private fun ifItHolds(work: () -> Unit): Unit = synchronized(lock) { if (holds) work() }
    }

    private companion object {
        const val TAG = "tv-receiver"
    }
}
