package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal class TargetDecks(
    private val dir: File,
    private val scope: CoroutineScope,
    private val sounds: TargetSounds,
    private val sources: List<TargetSource>,
    private val reporter: ProgressReporter = ProgressReporter.NONE,
    private val ownerId: () -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val warmDecks: Boolean = false,
    private val keepAwakeEveryMs: Long = KEEP_AWAKE_EVERY_MS,
) {
    private val guarded = scope.guarded("targets", "a target callback")
    private val decks = ConcurrentHashMap<String, TargetDeck>()
    private val lock = Mutex()
    private var known: List<FoundTarget> = emptyList()

    @Volatile
    private var lookedAt = 0L

    init {
        scope.launch {
            var sinceReport = 0L
            while (true) {
                delay(WATCH_EVERY_MS)
                sinceReport += WATCH_EVERY_MS
                decks.values.forEach { deck ->
                    runCatching { deck.watch() }.onFailure { e -> Diag.warn("targets", "watch failed", e) }
                    if (sinceReport >= REPORT_EVERY_MS) {
                        runCatching { deck.tick() }.onFailure { e -> Diag.warn("targets", "tick failed", e) }
                    }
                }
                if (sinceReport >= REPORT_EVERY_MS) sinceReport = 0
            }
        }
    }

    init {
        scope.launch {
            while (true) {
                delay(keepAwakeEveryMs)
                if (warmDecks) {
                    runCatching { all() }.onFailure { e ->
                        Diag.warn(
                            "targets",
                            "warming the decks failed",
                            e
                        )
                    }
                }
                decks.values.forEach { deck ->
                    launch {
                        runCatching { deck.keepAwake() }.onFailure { e ->
                            if (e is CancellationException) throw e
                            Diag.warn("targets", "keeping a target awake failed", e)
                        }
                    }
                }
            }
        }
    }

    fun sourcesChanged() {
        lookedAt = 0L
    }

    fun forget(id: String) {
        val held = decks.remove(id) != null
        val what = if (held) "deck dropped from memory (its saved queue stays on disk)" else "no deck is held for it"
        Diag.log("targets", "$id: forgotten, $what")
    }

    fun startInBackground(deck: TargetDeck): Job = scope.launch {
        runCatching { deck.startPending() }.onFailure { e ->
            if (e is CancellationException) throw e
            Diag.warn("targets", "starting what was queued failed", e)
        }
    }

    suspend fun all(): List<TargetState> = found(fresh = false).map { deckFor(it).state() }

    suspend fun deck(id: String): TargetDeck? {
        val found = found(fresh = false).firstOrNull { it.target.id == id }
        if (found == null) {
            Diag.warn(
                "targets",
                "no target $id among ${known.joinToString { it.target.id }}; not scanning"
            )
        }
        return found?.let(::deckFor)
    }

    private suspend fun found(fresh: Boolean): List<FoundTarget> = lock.withLock {
        if (fresh || clock() - lookedAt > LOOK_EVERY_MS) {
            known = sources.flatMap { source ->
                runCatching { source.find(fresh) }
                    .onFailure { Diag.warn("targets", "a target source failed", it) }
                    .getOrDefault(emptyList())
            }
            lookedAt = clock()
        }
        known
    }

    private fun deckFor(found: FoundTarget): TargetDeck {
        val deck = decks.computeIfAbsent(found.target.id) { newDeck(found) }
        deck.relabel(found.target)
        return deck
    }

    private fun newDeck(found: FoundTarget): TargetDeck {
        val kit = found.kit()
        return TargetDeck(
            found.target,
            kit.player,
            kit.link,
            sounds,
            File(dir, "target-${found.target.id}.json"),
            lookAhead = { next ->
                guarded.launch {
                    Diag.log("targets", "${found.target.id}: looking up ${next.item.id.value} ahead")
                    sounds.urlFor(next, found.target.kind.hasPicture)
                }
            },
            reporter = reporter,
            ownerId = ownerId,
            volumeControl = kit.volume,
            keeper = kit.keeper,
            scope = guarded,
        ).also { deck ->
            kit.player.onEnded = { failed -> guarded.launch { deck.ended(failed) } }
            kit.player.onLost = { reason -> guarded.launch { deck.lost(reason) } }
        }
    }

    private companion object {
        const val LOOK_EVERY_MS = 60_000L
        const val REPORT_EVERY_MS = 30_000L
        const val WATCH_EVERY_MS = 5_000L
        const val KEEP_AWAKE_EVERY_MS = 10_000L
    }
}
