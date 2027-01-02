package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isStill
import com.dewijones92.totum.domain.offersListenAndWatch
import com.dewijones92.totum.domain.picture

public val TargetState.showsPicture: Boolean
    get() = target.kind.hasPicture &&
        !sound.audioOnly &&
        current?.toQueueEntry()?.item?.picture.let { it != null && it != Picture.NO }

public val TargetState.offersListenOrWatch: Boolean
    get() = target.kind.hasPicture && target.kind != TargetKind.OWN_DEVICE &&
        current?.toQueueEntry()?.item?.let { it.offersListenAndWatch && !it.isStill } == true

public val PlayableItem.keepsItsPlace: Boolean
    get() = item.contentKind != MediaContentKind.MUSIC && item.contentKind != MediaContentKind.LIVE && !isStill

public val TargetState.offersSkipSilence: Boolean
    get() = !showsPicture

public val TargetState.offersBoost: Boolean
    get() = true

public val TargetState.offersCaptions: Boolean
    get() = captions.offered.isNotEmpty()

public val TargetState.isLive: Boolean
    get() = live || current?.toQueueEntry()?.item?.item?.contentKind == MediaContentKind.LIVE

public val TargetState.shownLengthMs: Long?
    get() = durationMs?.takeIf { !isLive && it > 0 }

public object TargetReporting {

    public fun reports(requester: Requester?, ownerId: String?): Boolean =
        requester != null && ownerId != null && requester.id == ownerId

    public fun videoIdToReport(entry: TargetEntry, signedIn: Boolean): String? {
        if (!entry.reportsToYouTube || !signedIn) return null
        val playable = entry.item.toPlayable() ?: return null
        val handle = playable.handle as? PlayHandle.Video ?: return null
        return HttpUrl.parse(handle.watchUrl.value)?.youTubeVideoId()
    }

    public fun why(entry: TargetEntry, signedIn: Boolean): String = when {
        !entry.reportsToYouTube ->
            "not queued from the phone that signed the Pi in (added by ${entry.addedBy ?: "unknown"})"
        !signedIn -> "the Pi is not signed in to YouTube"
        videoIdToReport(entry, signedIn = true) == null -> "not a YouTube video"
        else -> "reported"
    }
}

public object TargetColours {

    public const val PHONE_ID: String = "phone"
    public const val PHONE: Long = 0xFFFF8A3DL

    public val palette: List<Long> = listOf(
        0xFF0089B0L,
        0xFF7B3FE4L,
        0xFF1E9E5AL,
        0xFFD6336CL,
        0xFF2F6FEDL,
        0xFF00A39BL,
        0xFFC0392BL,
        0xFFA63FBFL,
        0xFF6B8E23L,
        0xFF607D8BL,
        0xFF8E6BBFL,
        0xFF0277BDL,
        0xFFB8527AL,
        0xFF5470C6L,
    )

    private const val FNV_OFFSET: Long = 0x811C9DC5L
    private const val FNV_PRIME: Long = 0x01000193L
    private const val MASK_32: Long = 0xFFFFFFFFL
    private const val BYTE_MASK: Long = 0xFFL
    private const val HASH_SEED: Long = 211L
    private val whitespace = Regex("\\s+")

    public fun of(colours: Map<String, Long>, id: String): Long = colours[id] ?: PHONE

    public fun forName(name: String): Long {
        val normalised = name.trim().lowercase().replace(whitespace, " ")
        var hash = (FNV_OFFSET xor HASH_SEED) and MASK_32
        for (byte in normalised.toByteArray(Charsets.UTF_8)) {
            hash = ((hash xor (byte.toLong() and BYTE_MASK)) * FNV_PRIME) and MASK_32
        }
        return palette[(hash % palette.size).toInt()]
    }

    public fun resolve(targets: List<Target>, overrides: Map<String, Long>): Map<String, Long> {
        val result = LinkedHashMap<String, Long>()
        result[PHONE_ID] = overrides[PHONE_ID] ?: PHONE
        targets.forEach { result[it.id] = overrides[it.id] ?: forName(it.label) }
        return result
    }

    public fun clashes(targets: List<Target>, resolved: Map<String, Long>): List<List<String>> =
        targets.groupBy({ resolved[it.id] }, { it.id }).filterKeys { it != null }.values.filter { it.size > 1 }
}

public data class SendPlan(
    val items: List<BackupItem>,
    val groupId: String?,
    val groupTitle: String?,
    val startItemId: String,
    val startAtMs: Long,
    val toRemove: List<Int>,
)

public fun SendPlan.request(from: Requester?): TargetQueueRequest = TargetQueueRequest(
    items = items,
    mode = QueueMode.PLAY,
    groupId = groupId,
    groupTitle = groupTitle,
    from = from,
    startAtMs = startAtMs,
    startItemId = startItemId,
)

public fun TargetQueueRequest.begunOf(itemId: String): Begun {
    val runs = !shuffle && (mode == QueueMode.PLAY || mode == QueueMode.REPLACE)
    val chosen = startItemId ?: items.singleOrNull()?.itemId ?: items.firstOrNull()?.itemId.takeIf { runs }
    return when {
        itemId != chosen -> Begun.LATER
        !shuffle && (startAtMs ?: 0) > 0 -> Begun.TOLD
        else -> Begun.CHOSEN
    }
}

public object SendTo {

    public fun plan(snapshot: QueueSnapshot, playingPositionMs: Long): SendPlan? {
        val at = snapshot.currentIndex
        val current = snapshot.entries.getOrNull(at) ?: return null
        val group = current.group
        val lastOfGroup = if (group == null) {
            at
        } else {
            var end = at
            while (snapshot.entries.getOrNull(end + 1)?.group?.id == group.id) end++
            end
        }
        val sent = (at..lastOfGroup).map { snapshot.entries[it] }
        return SendPlan(
            items = sent.map { it.item.toBackup() },
            groupId = group?.id,
            groupTitle = group?.title,
            startItemId = current.item.item.id.value,
            startAtMs = playingPositionMs.coerceAtLeast(0),
            toRemove = (at..lastOfGroup).toList(),
        )
    }
}

public enum class TargetConnection { LINKED, READY, WAKING, ASLEEP, RECONNECTING, PROBLEM }

public val TargetState.connection: TargetConnection
    get() = when {
        power == TargetPower.ASLEEP -> TargetConnection.ASLEEP
        power == TargetPower.WAKING -> TargetConnection.WAKING
        keepAwake == KeepAwake.RECONNECTING -> TargetConnection.RECONNECTING
        trouble != null || problem != null -> TargetConnection.PROBLEM
        linked || playing || keepAwake == KeepAwake.KEPT -> TargetConnection.LINKED
        else -> TargetConnection.READY
    }

public fun List<TargetState>.barFor(selected: String?): TargetState? =
    firstOrNull { it.target.id == selected }?.takeIf { it.current != null }

public enum class Doing { STARTING, PLAYING, PAUSED, IDLE }

public val TargetState.doing: Doing
    get() = when {
        starting -> Doing.STARTING
        current == null -> Doing.IDLE
        playing -> Doing.PLAYING
        power != TargetPower.ON -> Doing.IDLE
        else -> Doing.PAUSED
    }

public fun TargetState.doingLine(title: String?): String {
    val named = title?.takeIf { it.isNotBlank() }
    return when (doing) {
        Doing.STARTING -> "⏳ ${named ?: "Starting"}"
        Doing.PLAYING -> "▶️ ${named ?: "Playing"}"
        Doing.PAUSED -> "⏸️ ${named ?: "Paused"}"
        Doing.IDLE -> "⚪ Idle"
    }
}

public fun TargetState.stateLine(): String = doingLine(null)

public data class BarDecision(val state: TargetState?, val why: String)

public fun List<TargetState>.barDecision(selected: String?): BarDecision {
    val state = barFor(selected)
    val why = when {
        selected == null -> "this phone is the chosen device"
        state != null -> "${state.target.label} is chosen and has ${state.entries.size} queued, at=${state.at}"
        none { it.target.id == selected } -> "$selected is chosen but the Pi does not list it"
        else -> "$selected is chosen but has nothing playing or queued to show"
    }
    return BarDecision(state, why)
}
