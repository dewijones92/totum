package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.targets.TargetDecks
import com.dewijones92.totum.cli.serve.targets.guarded
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** Nothing of this shows anywhere until a phone has let a TV in: the gate lets no other caller through to it. */
internal fun CoroutineScope.farTvRoutes(
    tvs: FarTvs,
    targets: TargetDecks,
    streams: PiStreams,
    standing: TvStanding = TotumAuthStanding.fromEnv(),
    door: TvDoor = TvDoor(),
    lookEveryMs: Long = TvWatch.EVERY_MS,
): TvRoutes {
    val work = guarded(FarTvs.TAG, "what a far TV asked for")
    tvs.link.onCommand = { tv, command -> work.launch { targets.deck(tv)?.obey(command) } }
    tvs.keepWatching(this, targets::sourcesChanged)
    val watch = TvWatch(tvs, door, standing) { tv ->
        work.launch {
            targets.lostForGood(tv, "it is no longer let in")
            targets.sourcesChanged()
        }
    }
    launch(Dispatchers.IO) {
        while (true) {
            delay(lookEveryMs)
            runCatching { runInterruptible { watch.look() } }.onFailure { e ->
                if (e is CancellationException) throw e
                Diag.warn(FarTvs.TAG, "dewidebug looking whether the far TVs are still let in failed", e)
            }
        }
    }
    return TvRoutes(tvs, door, streams::serveSession)
}
