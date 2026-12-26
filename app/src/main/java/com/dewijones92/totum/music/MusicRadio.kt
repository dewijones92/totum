package com.dewijones92.totum.music

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.data.discover.DiscoverArtist
import com.dewijones92.totum.data.discover.DiscoverStep
import com.dewijones92.totum.data.discover.DiscoverWalk
import com.dewijones92.totum.data.notforme.NotForMe
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.radio.RadioPage
import com.dewijones92.totum.data.radio.RadioPickAsk
import com.dewijones92.totum.data.radio.RadioSources
import com.dewijones92.totum.data.radio.RadioTurn
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.data.radio.RecentlyHeard
import com.dewijones92.totum.data.radio.artistKey
import com.dewijones92.totum.data.radio.interleaveRadios
import com.dewijones92.totum.data.radio.mixTitle
import com.dewijones92.totum.data.radio.seedArtists
import com.dewijones92.totum.data.radio.songKeys
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.RadioBatch
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.RecentActions
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.aheadIn
import com.dewijones92.totum.queue.replaceAhead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.random.Random

@Suppress("TooManyFunctions")
class MusicRadio(
    private val catalogue: YouTubeMusicCatalogue,
    private val queue: PlaybackQueue,
    private val scope: CoroutineScope,
    private val recent: RecentActions? = null,
    file: java.io.File? = null,
    notForMe: NotForMe = NotForMe(),
    private val discover: Discover? = null,
    private val operations: Operations? = null,
    private val placementChooser: PlacementChooser? = null,
    variety: () -> RadioVariety = { RadioVariety.DEFAULT },
    heard: suspend () -> RecentlyHeard = { RecentlyHeard.NOTHING },
    random: Random = Random.Default,
    clock: () -> Long = System::currentTimeMillis,
) {
    private suspend fun placementFor(
        entryPoint: String,
        title: String,
        given: PlayPlacement?,
        offersVariety: Boolean = true,
    ): PlayPlacement? {
        if (given != null) return given
        val chooser = placementChooser ?: return PlayPlacement.NOW
        val picked = chooser.pick(entryPoint, title, offersVariety = offersVariety)
        if (picked == null) {
            Diag.log("radio", "dewidebug \"$title\" ($entryPoint): the question was cancelled, nothing started")
        }
        return picked
    }

    private val batches = RadioBatches(catalogue, notForMe, variety, heard, random, clock)
    private val saved = RadioFile(file)

    val dial: RadioVariety get() = batches.dial

    private val liveGroup = MutableStateFlow<String?>(null)
    val liveGroupId: StateFlow<String?> = liveGroup.asStateFlow()

    private val tunable = MutableStateFlow<RadioTuning?>(null)
    val tuning: StateFlow<RadioTuning?> = tunable.asStateFlow()

    @Volatile
    private var station: RadioStation? = null
        set(value) {
            field = value
            liveGroup.value = value?.group?.id
            tunable.value = value?.tuning
        }
    private var fetching: Job? = null

    @Volatile
    private var retuning = false

    val isActive: Boolean get() = station != null

    val activeGroupId: String? get() = station?.group?.id

    fun liveSummary(snapshot: QueueSnapshot = queue.state.value): String {
        val live = station ?: return "none (no radio is topping up; every radio block left in the queue is just songs)"
        val ahead = snapshot.entries.drop((snapshot.currentIndex + 1).coerceAtLeast(0))
            .count { it.group?.id == live.group.id }
        val playingIt = snapshot.current?.group?.id == live.group.id
        val toppingUp = !live.reachedPlayhead || playingIt
        return "${live.group.id} \"${live.group.title}\" topping up=$toppingUp ahead=$ahead " +
            "playingIt=$playingIt continuation=${live.sources.all.token != null} offered=${live.offered.size} " +
            if (live.walk != null) {
                "dial=none (Discover walks its own way)"
            } else {
                "dial=${dial.diagName} mood=${live.sources.mood?.name ?: "any"} sources=${live.sources.describe}"
            }
    }

    fun describe(): String = station?.let {
        "radio \"${it.group.title}\" seed=${it.seed.playlistId} offered=${it.offered.size} " +
            "continuation=${if (it.sources.all.token != null) "yes" else "none"} reached=${it.reachedPlayhead} " +
            "mood=${it.sources.mood?.name ?: "any"} sources=${it.sources.describe}"
    } ?: "no radio"

    init {
        scope.launch {
            queue.hydrated.first { it }
            restore()
            queue.state.collect(::onQueueChanged)
        }
    }

    suspend fun start(seed: RadioSeed, title: String, placement: PlayPlacement? = null): Boolean =
        startCounting(seed, title, placement) > 0

    private suspend fun startCounting(seed: RadioSeed, title: String, placement: PlayPlacement?): Int {
        val where = placementFor("radio start", title, placement) ?: return 0
        val group = QueueGroup(id = "$RADIO_GROUP_PREFIX${seed.playlistId}", title = "Radio · $title")
        Diag.log(
            "radio",
            "starting \"${group.title}\" from ${seed.videoId ?: "-"}/${seed.playlistId} params=${seed.params ?: "-"}"
        )
        val opening = when (val result = batches.open(batches.startingAt(seed), "start", emptyList())) {
            is MusicResult.Failure -> {
                Diag.warn("radio", "could not start \"${group.title}\": ${result.detail}")
                return 0
            }
            is MusicResult.Success -> result.value
        }
        if (opening.songs.isEmpty()) {
            Diag.warn("radio", "\"${group.title}\" came back with no songs; nothing queued")
            return 0
        }
        val seedArtists = seedArtists(opening.main.songs, seed.videoId)
        val wanted = batches.pick(
            "start",
            RadioBatches.Songs(opening.songs, opening.made, mood = null),
            RadioPickAsk(
                dial,
                seedArtists,
                opensWith = listOfNotNull(seed.openingSong),
                ownSongsStation = seed.isOwnSongsStation,
                opensWithSeedArtist = seed.openingSong == null,
            ),
        )
        begin(
            RadioStation(
                group,
                opening.sources,
                opening.songs.mapTo(mutableSetOf()) { it.videoId },
                seedArtists = seedArtists,
                ownSongs = seed.isOwnSongsStation,
                songs = wanted.songKeys(),
            ),
            wanted,
            where,
        )
        Diag.log(
            "radio",
            "\"${group.title}\" started with ${wanted.size} songs, sources=${opening.sources.describe}",
        )
        recent?.record(
            Pin.Radio(
                seed.videoId,
                seed.playlistId,
                title,
                opening.main.songs.firstOrNull()?.thumbnailUrl?.value,
                seed.params
            ),
            from = "radio",
        )
        return wanted.size
    }

    private fun begin(fresh: RadioStation, songs: List<MusicSong>, where: PlayPlacement) {
        fetching?.cancel()
        station = fresh
        saved.save(fresh)
        val source = MusicSources.radio(fresh.seed.playlistId)
        queue.placeAll(
            where,
            songs.map { it.toPlayable(source) },
            fresh.group,
            reason = PlayReason.Radio(fresh.group.title),
        )
    }

    suspend fun startMix(chosen: List<Pair<String, String>>, placement: PlayPlacement? = null): Boolean {
        val seeds = chosen.distinctBy { it.first }.take(MIX_SEEDS)
        if (seeds.size < chosen.size) {
            Diag.log(
                "radio",
                "mix: ${chosen.size} chosen, the first ${seeds.size} distinct used"
            )
        }
        val title = mixTitle(seeds.map { it.second })
        val where = placementFor("radio mix", title, placement) ?: return false
        val radioSeeds = seeds.map { RadioSeed.forSong(it.first) }
        Diag.log("radio", "starting a mix of ${seeds.size} song(s): ${seeds.joinToString { it.first }}")
        val results = coroutineScope { radioSeeds.map { seed -> async { catalogue.radio(seed) } }.awaitAll() }
        results.forEachIndexed { i, result ->
            if (result is MusicResult.Failure) {
                Diag.warn(
                    "radio",
                    "mix: no radio for ${seeds[i].first}: ${result.detail}"
                )
            }
        }
        val songsOf = results.map { (it as? MusicResult.Success)?.value?.songs.orEmpty() }
        val mixed = interleaveRadios(songsOf)
        if (mixed.isEmpty()) {
            Diag.warn("radio", "mix \"$title\": none of its seeds gave a radio; nothing queued")
            return false
        }
        val group = QueueGroup(
            id = "${RADIO_GROUP_PREFIX}mix:${seeds.joinToString("+") { it.first }}",
            title = "Radio · $title"
        )
        val sources = mixSources(radioSeeds.first(), results.first())
        val mixSeedArtists = seeds.indices.flatMapTo(mutableSetOf()) { seedArtists(songsOf[it], seeds[it].first) }
        val wanted = batches.pick(
            "mix",
            RadioBatches.Songs(mixed, "all of ${seeds.size} seeds", mood = null),
            RadioPickAsk(dial, mixSeedArtists, opensWith = seeds.map { it.first }),
        )
        begin(
            RadioStation(
                group,
                sources,
                mixed.mapTo(mutableSetOf()) { it.videoId },
                seedArtists = mixSeedArtists,
                songs = wanted.songKeys(),
            ),
            wanted,
            where,
        )
        Diag.log(
            "radio",
            "mix \"${group.title}\": ${wanted.size} of ${mixed.size} songs from ${songsOf.count { it.isNotEmpty() }} " +
                "of ${seeds.size} radios (${songsOf.joinToString { it.size.toString() }}), tops up from the first, " +
                "sources=${sources.describe}; not added to Recently, where a pin replays one song's radio",
        )
        return true
    }

    private fun mixSources(seed: RadioSeed, first: MusicResult<RadioBatch>): RadioSources {
        val fresh = batches.startingAt(seed)
        return when (first) {
            is MusicResult.Success -> fresh.answered(fresh.main(), fresh.all, first.value)
            is MusicResult.Failure -> fresh.copy(all = fresh.all.copy(page = RadioPage.Dry))
        }
    }

    suspend fun startDiscover(seed: DiscoverSeed, placement: PlayPlacement? = null): Boolean {
        val engine = discover ?: return false.also {
            Diag.warn("discover", "no discover engine here; \"${seed.title}\" not started")
        }
        val key = "discover:${seed.key}"
        if (operations?.isRunning(key) == true) {
            Diag.log("discover", "\"${seed.title}\" is already being found; ignoring a second tap")
            return false
        }
        val where = placementFor("discover start", seed.title, placement, offersVariety = false) ?: return false
        var started = false
        operations.tracking(key, OperationKind.DISCOVER, seed.title) { progress ->
            when (val begun = beginDiscover(engine, seed, progress, where)) {
                is DiscoverStart.Started -> OperationEnd.Done(begun.count).also { started = true }
                is DiscoverStart.RadioInstead -> OperationEnd.Done(
                    begun.count,
                    note = "📻 ${begun.why}, so this song's radio started instead",
                ).also { started = true }
                is DiscoverStart.NoneFound -> OperationEnd.NothingBecause(begun.why)
                is DiscoverStart.Unreachable -> OperationEnd.Failed("couldn't reach YouTube Music (${begun.why})")
            }
        }
        return started
    }

    private sealed interface DiscoverStart {
        data class Started(val count: Int) : DiscoverStart
        data class NoneFound(val why: String) : DiscoverStart
        data class RadioInstead(val count: Int, val why: String) : DiscoverStart
        data class Unreachable(val why: String) : DiscoverStart
    }

    private suspend fun beginDiscover(
        engine: Discover,
        seed: DiscoverSeed,
        progress: Operations.Progress?,
        where: PlayPlacement,
    ): DiscoverStart {
        var resolved = engine.resolve(seed)
        if (resolved is Discover.Resolved.Unreachable) {
            Diag.warn("discover", "\"${seed.title}\": could not look the seed up (${resolved.why}); trying once more")
            delay(DISCOVER_RETRY_PAUSE_MS)
            resolved = engine.resolve(seed)
        }
        val first = when (resolved) {
            is Discover.Resolved.Found -> resolved.artist
            Discover.Resolved.NotFound -> return DiscoverStart.NoneFound("no artist found to start from")
            is Discover.Resolved.Unreachable -> return DiscoverStart.Unreachable(resolved.why)
        }
        val begun = firstWalk(engine, seed, first, progress)
        val artist = begun.artist
        val walk = begun.walk
        val step = begun.step
        if (step.picks.isEmpty() && step.failure == null && walk.seedSimilarCount == 0) {
            songRadioInstead(seed, artist, step, where)?.let { return it }
        }
        val group = QueueGroup(
            id = "$DISCOVER_GROUP_PREFIX${artist.id}",
            title = "$DISCOVER_MARK from ${seed.title}",
        )
        if (step.picks.isEmpty()) {
            Diag.warn(
                "discover",
                "\"${group.title}\": nothing queued near ${artist.name} (dry=${step.dry}, failure=${step.failure}, " +
                    "reason=${step.reason})",
            )
            return step.failure?.let { DiscoverStart.Unreachable(it) }
                ?: DiscoverStart.NoneFound(step.reason ?: "nothing new near ${artist.name}")
        }
        val songs = step.picks.map { it.song }
        fetching?.cancel()
        station = RadioStation(
            group = group,
            sources = RadioSources.from(RadioSeed(null, "discover:${artist.id}")),
            offered = songs.mapTo(mutableSetOf()) { it.videoId },
            walk = walk,
        )
        saved.save(station)
        Diag.log("discover", "\"${group.title}\" started with ${songs.size} song(s) near ${artist.name} (${artist.id})")
        queue.placeAll(
            where,
            songs.map { it.toPlayable(MusicSources.discover(artist.id)) },
            group,
            reason = PlayReason.Radio(group.title),
        )
        progress?.report(playing = true)
        recent?.record(
            Pin.Discover(artist.id, artist.name, seed.title, songs.firstOrNull()?.thumbnailUrl?.value),
            from = "discover",
        )
        return DiscoverStart.Started(songs.size)
    }

    private suspend fun songRadioInstead(
        seed: DiscoverSeed,
        artist: DiscoverArtist,
        step: DiscoverStep,
        placement: PlayPlacement,
    ): DiscoverStart.RadioInstead? {
        val songId = seed.songId ?: return null
        val why = step.reason ?: "no similar artists for ${artist.name}"
        val count = startCounting(RadioSeed.forSong(songId), seed.title, placement)
        Diag.log("discover", "\"${seed.title}\": $why; started the song's own radio instead ($count song(s))")
        return if (count > 0) DiscoverStart.RadioInstead(count, why) else null
    }

    private fun onQueueChanged(snapshot: QueueSnapshot) {
        val now = station ?: return
        val currentGroup = snapshot.current?.group?.id
        if (currentGroup == now.group.id && !now.reachedPlayhead) station = now.copy(reachedPlayhead = true)
        val live = station ?: return
        when {
            snapshot.entries.none { it.group?.id == live.group.id } -> stop("its songs are no longer in the queue")
            live.reachedPlayhead && currentGroup != live.group.id -> if (!awayLogged) {
                awayLogged = true
                Diag.log("radio", "\"${live.group.title}\": playing something else, so not topping up until it is back")
            }
            else -> {
                awayLogged = false
                considerTopUp(snapshot, live)
            }
        }
    }

    private var awayLogged = false

    private fun considerTopUp(snapshot: QueueSnapshot, live: RadioStation) {
        val ahead = snapshot.entries.drop((snapshot.currentIndex + 1).coerceAtLeast(0))
            .count { it.group?.id == live.group.id }
        if (ahead > TOP_UP_WHEN_LEFT) return
        if (retuning || fetching?.isActive == true) return
        if (live.walk != null) return considerDiscoverTopUp(live, ahead)
        val queued = snapshot.entries.filter { it.group?.id == live.group.id }.map { it.item.item.id.value }
        if (live.exhaustedLogged || queued.isEmpty()) return
        fetching = scope.launch { topUp(live, ahead, attempt = 1) }
    }

    private fun considerDiscoverTopUp(live: RadioStation, ahead: Int) {
        if (live.exhaustedLogged) return
        fetching = scope.launch(PoliteGate.background()) { discoverTopUp(live, ahead, attempt = 1) }
    }

    private suspend fun discoverTopUp(from: RadioStation, ahead: Int, attempt: Int) {
        val walk = from.walk ?: return
        val engine = discover ?: return
        Diag.log(
            "discover",
            "\"${from.group.title}\": only $ahead left ahead, finding more " +
                "(attempt $attempt of $MAX_DISCOVER_ATTEMPTS)",
        )
        val step = engine.step(walk, DiscoverWalk.PAGES_PER_TOP_UP)
        val now = station
        if (now?.group?.id != from.group.id) {
            Diag.log("discover", "\"${from.group.title}\": stopped while finding; dropping ${step.picks.size} song(s)")
            return
        }
        val songs = step.picks.map { it.song }
        val added = queue.addToGroup(
            from.group,
            songs.map { it.toPlayable(MusicSources.discover(walk.seed.id)) },
            byYou = false,
        )
        station = now.copy(offered = now.offered + songs.map { it.videoId }, exhaustedLogged = step.dry)
        saved.save(station)
        Diag.log(
            "discover",
            "\"${from.group.title}\": +$added of ${songs.size} from ${step.pagesAsked} page(s) asked" +
                (step.failure?.let { "; couldn't reach YouTube Music ($it), will try again" } ?: "") +
                if (step.dry) "; nothing more in range, so no more top-ups until it is restarted" else "",
        )
        val stillShort = ahead + added <= TOP_UP_WHEN_LEFT
        if (stillShort && !step.dry && attempt < MAX_DISCOVER_ATTEMPTS) {
            delay(DISCOVER_PACE_MS)
            discoverTopUp(from, ahead + added, attempt + 1)
        }
    }

    private suspend fun topUp(from: RadioStation, ahead: Int, attempt: Int) {
        val turn = from.sources.next(dial)
        Diag.log("radio", "\"${from.group.title}\": only $ahead left ahead, fetching more (attempt $attempt)")
        val answer = when (val result = batches.ask(from.sources, turn, queuedSongs(from.group))) {
            is MusicResult.Failure -> {
                station?.takeIf { it.group.id == from.group.id }
                    ?.let { station = it.copy(sources = it.sources.passed(turn)) }
                Diag.warn(
                    "radio",
                    "\"${from.group.title}\": top-up failed (${result.detail}); will retry on the next change"
                )
                return
            }
            is MusicResult.Success -> result.value
        }
        val songs = answer.batch.songs
        val fresh = songs.filterNot { it.videoId in from.offered }
        val wanted = batches.pick(
            "top-up",
            RadioBatches.Songs(fresh, answer.made, from.sources.mood?.name),
            RadioPickAsk(
                dial,
                from.seedArtists,
                afterArtist = lastQueuedArtist(from.group),
                ownSongsStation = from.ownSongs,
                songsTaken = from.songs,
            ),
        )
        if (station?.group?.id != from.group.id) {
            Diag.log("radio", "\"${from.group.title}\": stopped while fetching; dropping ${songs.size} songs")
            return
        }
        val source = MusicSources.radio(answer.sources.all.seed.playlistId)
        val added = queue.addToGroup(from.group, wanted.map { it.toPlayable(source) }, byYou = false)
        val nothingLeft = turn is RadioTurn.CarryOn && answer.sources.next(dial) is RadioTurn.CarryOn
        station = from.copy(
            sources = answer.sources,
            offered = from.offered + songs.map { it.videoId },
            reachedPlayhead = station?.reachedPlayhead ?: from.reachedPlayhead,
            exhaustedLogged = added == 0 && nothingLeft,
            songs = from.songs + wanted.songKeys(),
        )
        saved.save(station)
        Diag.log(
            "radio",
            "\"${from.group.title}\": +$added of ${songs.size} from ${answer.made} " +
                "(${songs.size - fresh.size} offered before), sources=${answer.sources.describe}",
        )
        if (added == 0 && !nothingLeft && attempt < MAX_EMPTY_ATTEMPTS) {
            station?.let { topUp(it, ahead, attempt + 1) }
        }
    }

    private fun queuedSongs(group: QueueGroup): List<String> =
        queue.state.value.entries.filter { it.group?.id == group.id }.map { it.item.item.id.value }

    private fun lastQueuedArtist(group: QueueGroup): String? =
        queue.state.value.entries.lastOrNull { it.group?.id == group.id }?.item?.item?.author

    suspend fun retune(mood: String?): Boolean {
        val live = station
        val subject = live?.group?.title ?: "the radio"
        if (operations?.isRunning(RETUNE_KEY) == true) {
            Diag.log("radio", "dewidebug re-tune of \"$subject\": already re-tuning; ignoring a second tap")
            return false
        }
        val end = operations.tracking(RETUNE_KEY, OperationKind.TUNE_RADIO, subject) { progress ->
            retuneNow(live, mood, progress)
        }
        return end is OperationEnd.Done
    }

    private suspend fun retuneNow(asked: RadioStation?, mood: String?, progress: Operations.Progress?): OperationEnd {
        val blocked = when {
            asked == null -> "no radio is live"
            asked.walk != null -> "Discover finds its own way, so it has no dial"
            queuedSongs(asked.group).isEmpty() -> "its songs are not in ${DeviceWord.thisDevice}'s queue$sentTo"
            else -> null
        }
        if (blocked != null) return notRetuned(asked, blocked)
        retuning = true
        try {
            fetching?.cancelAndJoin()
            val live = station ?: return notRetuned(asked, "it stopped meanwhile")
            return swapAhead(live, mood, progress)
        } finally {
            retuning = false
            onQueueChanged(queue.state.value)
        }
    }

    private val sentTo: String get() = queue.destination?.elsewhere()?.let { ", which is playing on $it" }.orEmpty()

    private suspend fun swapAhead(from: RadioStation, mood: String?, progress: Operations.Progress?): OperationEnd {
        val tuned = from.sources.tunedTo(mood)
        if (mood != null && tuned.mood == null) return notRetuned(from, "the mood $mood is no longer on offer")
        val opening = when (val result = batches.open(tuned, "re-tune", queuedSongs(from.group))) {
            is MusicResult.Failure -> {
                Diag.warn(
                    "radio",
                    "dewidebug re-tune of \"${from.group.title}\" failed: ${result.detail}; queue untouched",
                )
                return OperationEnd.Failed("couldn't reach YouTube Music (${result.detail})")
            }
            is MusicResult.Success -> result.value
        }
        val before = queue.state.value
        val going = before.aheadIn(from.group.id).map { it.item.item.id.value }.toSet()
        val taken = from.offered + before.entries.map { it.item.item.id.value } - going
        val fresh = opening.songs.filterNot { it.videoId in taken }
        val wanted = batches.pick(
            "re-tune",
            RadioBatches.Songs(fresh, opening.made, mood),
            RadioPickAsk(
                dial,
                from.seedArtists,
                afterArtist = queue.state.value.current?.item?.item?.author,
                ownSongsStation = from.ownSongs,
                songsTaken = from.songsHadBy(before),
            ),
        )
        progress?.report(found = wanted.size)
        val now = station?.takeIf { it.group.id == from.group.id }
            ?: return notRetuned(from, "another radio started meanwhile")
        if (wanted.isEmpty()) return notRetuned(from, "YouTube Music had nothing new for it")
        val source = MusicSources.radio(opening.sources.all.seed.playlistId)
        val stillGoing = queue.state.value.aheadIn(from.group.id).map { it.item.item.id.value }.toSet()
        val songsHad = now.songsHadBy(queue.state.value)
        queue.replaceAhead(from.group, wanted.map { it.toPlayable(source) })
        station = now.copy(
            sources = opening.sources,
            offered = now.offered - stillGoing + opening.songs.map { it.videoId },
            exhaustedLogged = false,
            songs = songsHad + wanted.songKeys(),
        )
        saved.save(station)
        val elsewhere = queue.destination?.elsewhere()
        val inputs = "dial=${dial.diagName} mood=${mood ?: "any"} sources=[${opening.made}] " +
            "playing on=${elsewhere ?: "this phone"}"
        Diag.log(
            "radio",
            "dewidebug re-tune of \"${from.group.title}\": ${stillGoing.size} song(s) ahead replaced by " +
                "${wanted.size} [$inputs]",
        )
        FirstUses.note(FirstUses.Feature.RADIO_RETUNED, inputs, "${stillGoing.size} replaced by ${wanted.size}")
        return OperationEnd.Done(
            wanted.size,
            note = elsewhere?.let {
                "📱 Only ${DeviceWord.thisDevice}'s queue changed: $it keeps the songs it was sent"
            },
        )
    }

    private fun notRetuned(live: RadioStation?, why: String): OperationEnd {
        Diag.log("radio", "dewidebug re-tune of \"${live?.group?.title ?: "nothing"}\": nothing changed, because $why")
        return OperationEnd.NothingBecause(why)
    }

    private fun stop(why: String) {
        val ended = station ?: return
        Diag.log("radio", "\"${ended.group.title}\" stopped topping up: $why")
        fetching?.cancel()
        station = null
        saved.save(null)
    }

    private fun restore() {
        val kept = saved.read() ?: return
        val group = kept.group
        if (queue.state.value.entries.none { it.group?.id == group.id }) {
            Diag.log("radio", "saved radio \"${group.title}\" is no longer in the queue; not restoring it")
            saved.forget()
            return
        }
        val walk = restoredWalk(kept)
        if (kept.isDiscover && walk == null) {
            Diag.log("discover", "saved discover \"${group.title}\" cannot be rebuilt here; not restoring it")
            saved.forget()
            return
        }
        if (kept.unreadableMood) {
            Diag.warn("radio", "dewidebug \"${group.title}\": its saved mood cannot be read here, so it plays any mood")
        }
        station = RadioStation(
            group = group,
            sources = kept.sources,
            offered = kept.offered,
            reachedPlayhead = true,
            walk = walk,
            seedArtists = restoredSeedArtists(kept),
            ownSongs = kept.ownSongs,
            songs = kept.songs ?: queue.state.value.entries.filter { it.group?.id == group.id }.queuedSongKeys(),
        )
        Diag.log("radio", "restored \"${group.title}\" after a restart: ${describe()}")
    }

    private fun restoredSeedArtists(kept: RadioFile.Saved): Set<String> {
        if (kept.seedArtists.isNotEmpty()) return kept.seedArtists
        val firstQueued = queue.state.value.entries.firstOrNull { it.group?.id == kept.group.id }?.item?.item?.author
        val derived = setOfNotNull(artistKey(firstQueued))
        Diag.log(
            "radio",
            "dewidebug \"${kept.group.title}\": no saved seed artist, so the artist of its first queued song counts " +
                "as the seed's for the cap [seedArtists=${derived.ifEmpty { setOf("none") }}]",
        )
        return derived
    }

    private fun restoredWalk(kept: RadioFile.Saved): DiscoverWalk? {
        if (!kept.isDiscover) return null
        val engine = discover ?: return null
        val id = kept.artistId.ifEmpty { return null }
        val name = kept.artistName.ifEmpty { id }
        val played = queue.state.value.entries.filter { it.group?.id == kept.group.id }.mapNotNull { entry ->
            entry.item.item.sourceUrl?.youTubeChannelId?.let { DiscoverArtist(it, entry.item.item.author ?: it) }
        }
        val title = kept.group.title.removePrefix("$DISCOVER_MARK from ")
        return engine.walkFrom(DiscoverArtist(id, name), title, kept.offered, played)
    }

    private companion object {
        const val TOP_UP_WHEN_LEFT = 3
        const val MAX_EMPTY_ATTEMPTS = 3
        const val MAX_DISCOVER_ATTEMPTS = 3
        const val DISCOVER_PACE_MS = 1_500L
        const val RETUNE_KEY = "radio-retune"
    }
}

const val RADIO_GROUP_PREFIX: String = "radio:"
const val DISCOVER_GROUP_PREFIX: String = "radio:discover:"
const val DISCOVER_MARK: String = "🔭 Discover"
private const val MIX_SEEDS = 10
