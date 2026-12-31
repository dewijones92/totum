package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.safeCopy
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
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
    private val plays: PlayJournalKeeper? = null,
    private val playLookEveryMs: Long = PLAY_LOOK_EVERY_MS,
    private val places: DevicePlacesKeeper? = null,
) {
    private val guarded = scope.guarded("targets", "a target callback")
    private val decks = ConcurrentHashMap<String, TargetDeck>()
    private val lock = Mutex()
    private var known: List<FoundTarget> = emptyList()

    /** The first one only learns what plays already. */
    @Volatile
    var looks = 0
        private set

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
                    runCatching { found(fresh = false).forEach(::deckFor) }.onFailure { e ->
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

    init {
        val journal = plays
        if (journal != null) {
            scope.launch {
                while (true) {
                    delay(playLookEveryMs)
                    runCatching { lookForThe(journal) }
                        .onFailure { e ->
                            if (e is CancellationException) throw e
                            Diag.warn("targets", "dewidebug plays journal: looking at the decks failed", e)
                        }
                }
            }
        }
    }

    private fun lookForThe(journal: PlayJournalKeeper) {
        journal.noteWholeLook("the Pi looking on its own") { decks.values.map { it.look() } }
        if (++looks % LOOKS_PER_LOG != 0) return
        Diag.log(
            "targets",
            "dewidebug plays journal: $looks looks so far, one every ${playLookEveryMs}ms; queue rows built since " +
                "the start, by the looks and by all else: " +
                decks.entries.joinToString { (id, deck) -> "$id=${deck.rowsBuilt}" }.ifEmpty { "no device is held" },
        )
    }

    fun noteAnswered(deck: TargetDeck) {
        plays?.noteOne("a request was answered") { deck.look() }
    }

    fun playsAfter(after: Long?, places: DevicePlacesAsk? = null): TargetPlaysAnswer? =
        plays?.answer(after)?.copy(places = places?.let { this.places?.answer(it) })

    fun saveOnShutdown(): Thread = Thread(
        { runBlocking { withTimeoutOrNull(SHUTDOWN_SAVE_MS) { saveAll("the JVM is shutting down") } } },
        "totum-save-decks",
    ).also {
        Runtime.getRuntime().addShutdownHook(it)
        Diag.log("targets", "dewidebug a shutdown hook will save every held deck's place (limit ${SHUTDOWN_SAVE_MS}ms)")
    }

    suspend fun saveAll(why: String) {
        val held = decks.values.safeCopy()
        Diag.log("targets", "dewidebug saving ${held.size} deck(s) before the process ends ($why)")
        held.forEach { deck ->
            runCatching { deck.saveForShutdown(why) }.onFailure { e ->
                if (e is CancellationException) throw e
                Diag.warn("targets", "saving a deck for shutdown failed", e)
            }
        }
    }

    fun sourcesChanged() {
        lookedAt = 0L
    }

    /** [over] is why nothing of it may stay, when nothing may: what plays there stops, and its saved queue goes. */
    fun forget(id: String, over: String? = null) {
        val deck = decks.remove(id)
        if (over != null) {
            guarded.launch {
                try {
                    deck?.close(over)
                } finally {
                    DeckStore(savedQueueOf(id, dir)).erase(id, over)
                }
            }
        }
        val what = if (deck != null) "deck dropped from memory" else "no deck is held for it"
        Diag.log("targets", "$id: forgotten, $what (its saved queue ${if (over == null) "stays on disk" else "goes"})")
    }

    /** What queues are held or saved under, also those of targets that are not there now. */
    val queues: Set<String>
        get() = decks.keys + dir.list().orEmpty().filter { it.startsWith(SAVED) && it.endsWith(JSON) }
            .map { it.removePrefix(SAVED).removeSuffix(JSON) }

    fun startInBackground(deck: TargetDeck): Job = scope.launch {
        runCatching { deck.startPending() }.onFailure { e ->
            if (e is CancellationException) throw e
            Diag.warn("targets", "starting what was queued failed", e)
        }
    }

    suspend fun all(): List<TargetState> = found(fresh = false).map { deckFor(it).state() }

    fun itemsInUse(): Set<String> = decks.values.map { it.state() }
        .filter { it.playing || it.starting || it.linked }
        .mapNotNull { it.current?.item?.itemId }
        .toSet()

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
            lookedAt = clock()
            known = sources.flatMap { source ->
                runCatching { source.find(fresh) }
                    .onFailure { Diag.warn("targets", "a target source failed", it) }
                    .getOrDefault(emptyList())
            }
        }
        known
    }

    private fun deckFor(found: FoundTarget): TargetDeck {
        val deck = decks.computeIfAbsent(found.keptAs) { newDeck(found) }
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
            savedQueueOf(found.keptAs, dir),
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
            places = places,
            scope = guarded,
        ).also { deck ->
            kit.player.onEnded = { failed -> guarded.launch { deck.ended(failed) } }
            kit.player.onLost = { reason -> guarded.launch { deck.lost(reason) } }
            kit.player.onSeekRefused = { positionMs, why -> guarded.launch { deck.seekRefused(positionMs, why) } }
            kit.player.onPlaysNow = { playing -> guarded.launch { deck.deviceSays(playing) } }
        }
    }

    private companion object {
        const val LOOK_EVERY_MS = 60_000L
        const val REPORT_EVERY_MS = 30_000L
        const val WATCH_EVERY_MS = 5_000L
        const val KEEP_AWAKE_EVERY_MS = 10_000L
        const val PLAY_LOOK_EVERY_MS = 2_000L
        const val LOOKS_PER_LOG = 1_800
        const val SHUTDOWN_SAVE_MS = 8_000L
    }
}

private const val SAVED = "target-"
private const val JSON = ".json"

private fun savedQueueOf(id: String, dir: File) = File(dir, "$SAVED$id$JSON")
