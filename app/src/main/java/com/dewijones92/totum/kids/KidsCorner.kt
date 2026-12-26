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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class KidsCorner(
    private val store: KidsStore,
    private val lock: KidLock,
    val voice: KidsVoice,
    private val own: OwnSounds = NoOwnSounds,
    phoneSound: PhoneSound = NobodyElseSounds,
    alarmRings: () -> Boolean = { false },
    alarms: Flow<Boolean> = emptyFlow(),
    val driver: KeptDriver = KeptDriver(),
    private val quietenThisPhone: () -> Unit = {},
) {
    private val state = MutableStateFlow(store.read())
    val settings: StateFlow<KidsSettings> = state.asStateFlow()
    val recorded: Set<Clip> get() = own.kept.value
    private val ride = MutableStateFlow<Voyage?>(null)
    val journey: StateFlow<Voyage?> = ride.asStateFlow()
    val inTheGames = VoiceOfTheGames(voice, phoneSound, alarmRings, alarms)

    val diagnostics: Map<String, String>
        get() = mapOf(
            "kidsCorner.languages" to state.value.languages.joinToString { it.code },
            "kidsCorner.games" to state.value.games.joinToString { it.name.lowercase() },
            "kidsCorner.written" to if (state.value.written) state.value.reading.name.lowercase() else "off",
            "kidsCorner.clipsLeftOut" to state.value.leftOut.size.toString(),
            "kidsCorner.ownRecordings" to own.kept.value.size.toString(),
            "kidsCorner.driver" to driver.seen.value.told(),
            "kidsCorner.voyage" to store.voyage().train.name.lowercase(),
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

    fun rounds(): Rounds = Rounds(state.value, recorded = recorded)

    fun hear(clip: Clip) {
        if (lock.locked.value) return Diag.log(TAG, "locked for a child; the page plays nothing")
        voice.say(listOf(clip))
    }

    fun sayHello() {
        if (Driver.HELLO in own.kept.value) inTheGames.say(listOf(Driver.HELLO))
    }

    fun start(why: String) {
        if (rounds().games.isEmpty()) return Diag.log(TAG, "nothing is left to play; not opened from $why")
        Diag.log(TAG, "opened from $why")
        voice.stop()
        quietenThisPhone()
        lock.lock("the kids' corner", LockedOver.GAMES)
    }

    companion object {
        const val TAG = "kids"
    }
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
    )
