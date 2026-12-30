package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.jellyfin.isJellyfin
import com.dewijones92.totum.data.jellyfin.jellyfinId
import com.dewijones92.totum.data.queue.NextStack
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.playback.DEFAULT_CAPTION_LANGUAGE
import com.dewijones92.totum.playback.SleepFade
import com.dewijones92.totum.playback.VolumeBoost
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

@Serializable
public enum class TargetKind(
    public val hasPicture: Boolean,
    public val label: String,
    public val reachableAway: Boolean = false,
) {
    PHONE(true, "📱 Phone", reachableAway = true),
    SPEAKER(false, "🔈 Speaker"),
    TV(true, "📺 TV"),
    CHROMECAST(true, "📽️ Chromecast"),
    BROWSER(true, "🖥️ Browser"),
    OWN_DEVICE(true, "📲 Our own device", reachableAway = true),
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class Target(
    val id: String,
    val label: String,
    val kind: TargetKind = TargetKind.SPEAKER,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val host: String? = null,
)

@Serializable
public data class Requester(val id: String, val label: String)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class SoundSettings(
    val skipSilence: Boolean = false,
    val boost: VolumeBoost = VolumeBoost.OFF,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val audioOnly: Boolean = false,
) {
    val changesSound: Boolean get() = skipSilence || boost != VolumeBoost.OFF
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class TargetCaptions(
    val on: Boolean = true,
    val language: String = DEFAULT_CAPTION_LANGUAGE,
    val offered: List<String> = emptyList(),
    val shown: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val whyNone: String? = null,
)

@Serializable
public data class CaptionsAsk(val on: Boolean, val language: String? = null)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class TargetEntry(
    val item: BackupItem,
    val groupId: String? = null,
    val groupTitle: String? = null,
    val addedBy: String? = null,
    val reportsToYouTube: Boolean = false,
    val loop: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val addedAtMs: Long? = null,
    /** A file that only the device holding this list has. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val onlyThere: Boolean = false,
)

@Serializable
public enum class SleepKind { OFF, AFTER_TIME, AFTER_ITEMS }

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class TargetSleepAsk(
    val kind: SleepKind,
    val seconds: Int = 0,
    val fadeSeconds: Int = SleepFade.DEFAULT_LENGTH.inWholeSeconds.toInt(),
    val itemIds: List<String> = emptyList(),
    val title: String? = null,
    val switchOff: Boolean = false,
    val stop: Boolean = false,
    val treat: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val onlySwitchOff: Boolean = false,
)

@Serializable
public data class TargetSleep(
    val kind: SleepKind,
    val remainingMs: Long? = null,
    val itemsLeft: Int = 0,
    val title: String? = null,
    val fadeSeconds: Int = 0,
    val fading: Boolean = false,
    val switchesOff: Boolean = false,
)

@Serializable
public enum class TargetPower { ON, ASLEEP, WAKING }

@Serializable
public enum class VolumeMode { HARDWARE, SOFTWARE }

@Serializable
public enum class KeepAwake { KEPT, RECONNECTING, OUTSIDE_WINDOW }

@Serializable
public enum class TroubleKind {
    NOT_CONNECTED,
    SWITCH_ON,
    SWITCHED_OFF,
    WONT_WAKE,
    COULD_NOT_PLAY,
    YOUTUBE_BACKOFF,
    STALLED,
}

@Serializable
public data class TargetTrouble(
    val kind: TroubleKind,
    val itemId: String? = null,
    val reason: String? = null,
    val untilMs: Long? = null,
)

@Serializable
public enum class TargetPlays {
    ANYTHING,
    JELLYFIN_ONLY,
    ;

    public fun refusal(item: PlayableItem): String? = when (this) {
        ANYTHING -> null
        JELLYFIN_ONLY ->
            if (item.item.id.isJellyfin && item.item.id.jellyfinId() != null) null else ONLY_JELLYFIN
    }

    public companion object {
        public const val ONLY_JELLYFIN: String =
            "a Jellyfin app plays only films and episodes from the Jellyfin library"
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class CarriedOn(
    val itemId: String,
    val fromMs: Long,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val sentBy: String? = null,
)

@Serializable
public data class TargetNextStack(val tail: String, val behind: String? = null)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class TargetState(
    val target: Target,
    val entries: List<TargetEntry> = emptyList(),
    val at: Int = -1,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val volume: Int? = null,
    val volumeMode: VolumeMode? = null,
    val keepAwake: KeepAwake? = null,
    val linked: Boolean = false,
    val problem: String? = null,
    val sound: SoundSettings = SoundSettings(),
    val repeat: RepeatMode = RepeatMode.OFF,
    val live: Boolean = false,
    val power: TargetPower = TargetPower.ON,
    val switchedOnByHand: Boolean = false,
    val starting: Boolean = false,
    val trouble: TargetTrouble? = null,
    val sleep: TargetSleep? = null,
    val startsApp: Boolean = false,
    val canSwitchOff: Boolean = false,
    val powerNote: String? = null,
    val plays: TargetPlays = TargetPlays.ANYTHING,
    val captions: TargetCaptions = TargetCaptions(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val nextStack: TargetNextStack? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val anchor: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val ranOut: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val revision: Long = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val entriesUnchanged: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val revisionMark: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val change: QueueChange? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val skips: TargetSkips? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val lastStart: TargetStartTimes? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val startsAt: Map<String, Long> = emptyMap(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val carriedOn: CarriedOn? = null,
    /** The TV or speaker an [TargetKind.OWN_DEVICE] plays through. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val through: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val gameOpen: Boolean = false,
    /** The home server's device that new plays on an [TargetKind.OWN_DEVICE] go to. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val sendsTo: String? = null,
    /** How long an [TargetKind.OWN_DEVICE] was not heard. The phone that looks fills it in. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val heardAgoMs: Long? = null,
    /** As [SendingText] writes it, so a word that only a newer Pi knows never costs a phone the rest of the state. */
    @SerialName("sending") @EncodeDefault(EncodeDefault.Mode.NEVER) val sendingText: String? = null,
) {
    val sending: Sending? by lazy(LazyThreadSafetyMode.PUBLICATION) { sendingText?.let(SendingText::read) }

    val current: TargetEntry? get() = entries.getOrNull(at)
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class TargetsAnswer(
    val targets: List<TargetState>,
    val browserAddress: String? = null,
    val queueEdits: Int = 0,
    /** Whether the Pi can look a karaoke song up; one of an older version cannot (ADR 330). */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val karaoke: Boolean = false,
)

@Serializable
public enum class QueueMode { REPLACE, NEXT, END, PLAY }

@Serializable
public data class HandedResolve(val watchUrl: String, val lookup: String)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class TargetQueueRequest(
    val items: List<BackupItem>,
    val mode: QueueMode,
    val shuffle: Boolean = false,
    val groupId: String? = null,
    val groupTitle: String? = null,
    val from: Requester? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val sleep: TargetSleepAsk? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val startAtMs: Long? = null,
    val startItemId: String? = null,
    val repeat: RepeatMode? = null,
    val loop: Boolean = false,
    val understandsStarting: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val handed: List<HandedResolve> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val skipCategories: List<String>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val places: Map<String, Long>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val karaoke: KaraokePageAsk? = null,
) {
    val group: QueueGroup? get() = groupOf(groupId, groupTitle)
}

@Serializable
public enum class TargetAction {
    PLAY,
    PAUSE,
    NEXT,
    PREVIOUS,
    JUMP,
    SEEK,
    VOLUME,
    STOP,
    REMOVE,
    SOUND,
    REPEAT,
    WAKE,
    SLEEP,
    SWITCH_OFF,
    CAPTIONS,
    PLACE_IN_ORDER,
    RESTORE_ORDER,
    PLACE_CURRENT_AFTER,
    EDIT,
    UNDO,
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class TargetControl(
    val action: TargetAction,
    val index: Int? = null,
    val positionMs: Long? = null,
    val volume: Int? = null,
    val sound: SoundSettings? = null,
    val repeat: RepeatMode? = null,
    val itemId: String? = null,
    val itemIds: List<String>? = null,
    val sleep: TargetSleepAsk? = null,
    val stopIfCurrent: Boolean = false,
    val captions: CaptionsAsk? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val playingId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val edit: QueueEdit? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val revision: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val karaoke: KaraokePageAsk? = null,
)

public fun QueueEntry.toTargetEntry(from: Requester? = null, ownerId: String? = null): TargetEntry = TargetEntry(
    item.toBackup(),
    group?.id,
    group?.title,
    from?.label,
    TargetReporting.reports(from, ownerId),
    addedAtMs = addedAt?.toEpochMilli(),
)

public fun TargetEntry.toQueueEntry(): QueueEntry? =
    item.toPlayable()?.let { QueueEntry(it, groupOf(groupId, groupTitle), addedAtMs?.let(Instant::ofEpochMilli)) }

public fun QueueSnapshot.toTargetEntries(): List<TargetEntry> = entries.map { it.toTargetEntry() }

public fun TargetState.toSnapshot(): QueueSnapshot = entries.toSnapshot(at, nextStack, anchor)

public fun List<TargetEntry>.toSnapshot(
    at: Int,
    nextStack: TargetNextStack? = null,
    anchor: String? = null,
): QueueSnapshot {
    val kept = mapNotNull { it.toQueueEntry() }.distinctBy { it.item.item.id }
    val playing = getOrNull(at)?.toQueueEntry()?.item?.item?.id
    return QueueSnapshot(
        kept,
        currentIndex = kept.indexOfFirst { it.item.item.id == playing },
        anchor = anchor?.let(::MediaItemId),
        nextStack = nextStack?.let { NextStack(MediaItemId(it.tail), it.behind?.let(::MediaItemId)) },
    )
}

public fun NextStack.toTarget(): TargetNextStack = TargetNextStack(tail.value, behind?.value)

public val TargetsJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private fun groupOf(id: String?, title: String?): QueueGroup? = id?.let { QueueGroup(it, title ?: it) }
