package com.dewijones92.totum.kids

import android.content.Context
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.withExtra
import com.dewijones92.totum.cast.CastTarget
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.playback.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

class KidsCorner(
    private val store: KidsStore,
    private val lock: KidLock,
    val voice: KidsVoice,
    private val own: OwnSounds = NoOwnSounds,
    phoneSound: PhoneSound = NobodyElseSounds,
    alarmRings: () -> Boolean = { false },
    alarms: Flow<Boolean> = emptyFlow(),
    val driver: KeptDriver = KeptDriver(),
    music: KidsMusic = NoKidsMusic,
    internal var now: () -> Long = { System.nanoTime() / NANOS_IN_A_MS },
    private val today: () -> Long = { LocalDate.now().toEpochDay() },
    private val quietenThisPhone: () -> Unit = {},
) {
    private val state = MutableStateFlow(store.read())
    val settings: StateFlow<KidsSettings> = state.asStateFlow()
    private val ride = MutableStateFlow<Voyage?>(null)
    val journey: StateFlow<Voyage?> = ride.asStateFlow()
    private val goes by lazy { MutableStateFlow(store.howItGoes().of()) }
    val progress: StateFlow<Progress> by lazy { goes.asStateFlow() }
    val recorded: Set<Clip> get() = own.kept.value
    private var began = now()
    val inTheGames = VoiceOfTheGames(voice, phoneSound, alarmRings, alarms, music)

    val diagnostics: Map<String, String>
        get() = mapOf(
            "kidsCorner.languages" to state.value.languages.joinToString { it.code },
            "kidsCorner.games" to state.value.games.joinToString { it.name.lowercase() },
            "kidsCorner.written" to if (state.value.written) state.value.reading.name.lowercase() else "off",
            "kidsCorner.clipsLeftOut" to state.value.leftOut.size.toString(),
            "kidsCorner.ownRecordings" to own.kept.value.size.toString(),
            "kidsCorner.driver" to driver.seen.value.told(),
            "kidsCorner.voyage" to store.voyage().train.name.lowercase(),
            "kidsCorner.lesson" to (store.voyage().lesson?.name?.lowercase() ?: "done"),
            "kidsCorner.music" to if (state.value.music) "on" else "off",
        )

    fun change(what: String, by: (KidsSettings) -> KidsSettings) {
        val next = by(state.value)
        Diag.log(TAG, "settings: $what")
        store.write(next)
        state.value = next
    }

    fun voyage(): Voyage = store.voyage()

    suspend fun readTheJourney() {
        if (ride.value == null) ride.compareAndSet(null, withContext(Dispatchers.IO) { store.voyage() })
    }

    fun keep(voyage: Voyage) {
        store.keep(voyage)
        ride.value = voyage
    }

    fun rounds(): Rounds = Rounds(state.value, recorded = recorded, progress = { goes.value })

    fun played(round: Round, effort: Effort): Boolean {
        val before = goes.value
        val next = before.played(round, effort, today())
        if (next == before) return false
        val skill = Skill.of(round.game, round.language)
        if (next.level(skill).step != before.level(skill).step) Diag.log(TAG, "a level moved by itself")
        keep(next)
        return next.level(skill).pennants > before.level(skill).pennants
    }

    fun follows(by: (Progress) -> Progress) {
        val before = goes.value
        val next = by(before)
        if (next == before) return
        val moves = next.sizes.any { (of, size) -> size.step != before.size(of, state.value.languages).step }
        if (moves) Diag.log(TAG, "a size moved by itself")
        keep(next)
    }

    fun byHand(what: String, by: (Progress) -> Progress) {
        Diag.log(TAG, "how it goes, by hand: $what")
        keep(by(goes.value))
    }

    fun startAgain(what: StartAgain): () -> Unit {
        val before = goes.value
        val ride = voyage()
        byHand("${what.javaClass.simpleName} was started again") { it.without(what) }
        if (what == StartAgain.OfTheJourney || what == StartAgain.OfEverything) keep(Voyage())
        return {
            byHand("undone") { before }
            keep(ride)
        }
    }

    private fun keep(progress: Progress) {
        store.keep(store.howItGoes().with(progress))
        goes.value = progress
    }

    fun hear(clip: Clip) {
        if (lock.locked.value) return Diag.log(TAG, "locked for a child; the page plays nothing")
        voice.stop()
        voice.say(listOf(clip))
    }

    fun sayHello() {
        if (Driver.HELLO in own.kept.value) inTheGames.say(listOf(Driver.HELLO))
    }

    fun start(why: String) {
        if (rounds().games.isEmpty()) return Diag.log(TAG, "nothing is left to play; not opened from $why")
        Diag.log(TAG, "opened from $why")
        voice.stop()
        began = now()
        quietenThisPhone()
        lock.lock("the kids' corner", LockedOver.GAMES)
    }

    fun visitEndsInMs(): Long? = state.value.visit.leftMs(now() - began)

    companion object {
        const val TAG = "kids"
        private const val NANOS_IN_A_MS = 1_000_000L
    }
}

internal fun KidsCorner.did(act: Act) = follows { it.did(act) }

internal fun KidsCorner.hears(tune: Tune?) = inTheGames.plays(tune.takeIf { settings.value.music })

internal fun KidsCorner.changeTheJourney(what: String, by: (Voyage) -> Voyage) {
    Diag.log(KidsCorner.TAG, "the journey, by hand: $what")
    keep(by(voyage()))
}

internal fun quietenThisPhone(controller: PlaybackController, elsewhere: () -> String?) {
    val state = controller.state.value
    val where = elsewhere()
    when {
        state == null || !state.wantsToPlay -> Diag.log(KidsCorner.TAG, "nothing is playing here; nothing to pause")
        where != null -> Diag.log(KidsCorner.TAG, "what plays is on $where; it is left alone")
        else -> {
            Diag.log(KidsCorner.TAG, "paused ${state.itemId.value} at ${state.positionMs}ms; it stays paused")
            controller.setPlaying(false)
        }
    }
}

internal fun kidsCornerFor(c: AppContainer, context: Context): KidsCorner = KidsCorner(
    store = SharedPrefsKidsStore(context),
    lock = c.kidLock,
    voice = AssetKidsVoice(context, c.ownVoice),
    own = c.ownVoice,
    phoneSound = AndroidPhoneSound(context),
    alarmRings = { c.dailyAlarms.ringingNow },
    alarms = c.dailyAlarms.view.map { it.ringing }.distinctUntilChanged(),
    driver = KeptDriver(File(context.noBackupFilesDir, "kids-driver")),
    music = KidsMusicMadeHere(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)),
    quietenThisPhone = { quietenThisPhone(c) },
)

internal fun quietenThisPhone(c: AppContainer) = quietenThisPhone(c.playbackController) {
    CastTarget.device.value ?: CastTarget.screen?.label ?: c.kidLock.tv.value
}

internal fun BackupService.BackupSettings.withKidsCorner(corner: KidsCorner): BackupService.BackupSettings =
    withExtra(
        key = "kidscorner.v1",
        tag = KidsCorner.TAG,
        what = "the kids' corner choices",
        read = { KidsSettings.encode(corner.settings.value) },
        apply = { text -> corner.change("restored from a backup") { KidsSettings.decode(text) } },
    ).withExtra(
        key = "kidsheld.v1",
        tag = KidsCorner.TAG,
        what = "what is held in the kids' corner",
        read = { Held.encode(corner.progress.value.held()) },
        apply = { text ->
            val held = Held.decode(text)
            corner.byHand("what is held came back from a backup") { it.holding(held, corner.settings.value.languages) }
        },
    )
