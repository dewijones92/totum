package com.dewijones92.totum.cli.serve.speakers

import com.dewijones92.totum.cli.serve.LogOnChange
import com.dewijones92.totum.cli.serve.relay.SoundCut
import com.dewijones92.totum.cli.serve.targets.FoundTarget
import com.dewijones92.totum.cli.serve.targets.LinkPresence
import com.dewijones92.totum.cli.serve.targets.TargetKit
import com.dewijones92.totum.cli.serve.targets.TargetLink
import com.dewijones92.totum.cli.serve.targets.TargetSource
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TroubleKind
import kotlinx.coroutines.delay

internal data class FoundSpeaker(val speaker: Target, val mac: String)

internal class BluezSpeakers(private val shell: Shell, private val changes: LogOnChange = LogOnChange("speakers")) {
    suspend fun find(): List<FoundSpeaker> {
        val listed = shell.run(listOf("bluetoothctl", "devices", "Paired"))
            ?: shell.run(listOf("bluetoothctl", "paired-devices"))
            ?: return emptyList<FoundSpeaker>().also { Diag.warn("speakers", "bluetoothctl gave no paired devices") }
        val found = DEVICE.findAll(listed).toList().mapNotNull { match ->
            val mac = match.groupValues[1]
            val info = shell.run(listOf("bluetoothctl", "info", mac)).orEmpty()
            val label = ALIAS.find(info)?.groupValues?.get(1)?.trim() ?: match.groupValues[2].trim()
            FoundSpeaker(Target(idOf(mac), label, TargetKind.SPEAKER), mac).takeIf { AUDIO_SINK in info }
                .also {
                    if (it == null) {
                        changes.log("not-a-speaker:$mac", "paired $mac \"$label\" is not a speaker (no Audio Sink)")
                    }
                }
        }
        changes.log(
            "found",
            "found ${found.size} speaker(s): ${found.joinToString { "${it.speaker.label} ${it.mac}" }}"
        )
        return found
    }

    companion object {
        fun idOf(mac: String): String = mac.replace(":", "").lowercase()
        private val DEVICE = Regex("""(?m)^Device ([0-9A-F:]{17}) (.*)$""")
        private val ALIAS = Regex("""(?m)^\s*Alias: (.*)$""")
        private const val AUDIO_SINK = "Audio Sink"
    }
}

internal class BluezLink(
    private val mac: String,
    private val shell: Shell,
    private val pollMs: Long = POLL_MS,
    private val tries: Int = TRIES,
    override val switchedOnByHand: Boolean = false,
    private val clock: () -> Long = System::currentTimeMillis,
    private val keepAwake: Boolean = false,
    private val mpv: String = System.getenv("TOTUM_MPV") ?: "mpv",
) : TargetLink, KeepAwakeTransport {
    private val sink = "bluez_sink.${mac.replace(':', '_')}.a2dp_sink"
    private var connectedHere = false
    private val lookChanges = LogOnChange("speakers")

    @Volatile override var unreachable: TargetTrouble? = null
        private set

    @Volatile override var sinkWaitMs: Long = 0
        private set

    override val checkedWhileHeld: Boolean get() = true

    @Volatile override var power: TargetPower? = null
        private set

    override suspend fun look() {
        if (!switchedOnByHand) return
        val now = when (val look = lookForSink()) {
            is SinkLook.Found -> TargetPower.ON
            SinkLook.Missing -> TargetPower.ASLEEP
            is SinkLook.Unknown -> {
                lookChanges.log(
                    "look-unknown:$mac",
                    "dewidebug $mac is switched on by hand and could not be looked at: ${look.why}; " +
                        "it keeps looking ${power?.name ?: "unknown"}",
                )
                return
            }
        }
        if (now != power) Diag.log("speakers", "$mac is switched on by hand and now looks ${now.name}")
        power = now
    }

    override suspend fun connect(): String? {
        unreachable = null
        sinkWaitMs = 0
        if (sinkIndex() != null) {
            Diag.log("speakers", "$mac already linked, sink $sink")
            return sink
        }
        Diag.log(
            "speakers",
            "linking $mac: ${shell.run(listOf("bluetoothctl", "connect", mac))?.trim()?.lines()?.lastOrNull()}"
        )
        val waitingSince = clock()
        repeat(tries) { attempt ->
            if (sinkIndex() != null) {
                connectedHere = true
                sinkWaitMs = clock() - waitingSince
                Diag.log("speakers", "$mac linked after ${attempt + 1} look(s), sink $sink")
                return sink
            }
            delay(pollMs)
        }
        sinkWaitMs = clock() - waitingSince
        unreachable = TargetTrouble(if (switchedOnByHand) TroubleKind.SWITCH_ON else TroubleKind.NOT_CONNECTED)
        Diag.warn(
            "speakers",
            "$mac: no sink $sink after ${tries * pollMs / MS_PER_S}s " +
                "(${unreachable?.kind}, switchedOnByHand=$switchedOnByHand)"
        )
        return null
    }

    override suspend fun release() {
        if (keepAwake) {
            Diag.log("speakers", "$mac is kept awake, so it stays linked when Totum is done")
            return
        }
        if (!connectedHere) {
            Diag.log("speakers", "$mac was linked before Totum asked, left linked")
            return
        }
        val index = sinkIndex()
        val inputs = shell.run(listOf("pactl", "list", "short", "sink-inputs")).orEmpty().lines()
        val others = index?.let { i -> inputs.count { it.split('\t').getOrNull(1) == i } } ?: 0
        if (others > 0) {
            Diag.log("speakers", "$mac still playing $others other stream(s), left linked")
            return
        }
        connectedHere = false
        Diag.log(
            "speakers",
            "unlinking $mac: ${shell.run(listOf("bluetoothctl", "disconnect", mac))?.trim()?.lines()?.lastOrNull()}"
        )
    }

    override suspend fun linked(): Boolean = sinkIndex() != null

    override suspend fun presence(): LinkPresence = when (val look = lookForSink()) {
        is SinkLook.Found -> LinkPresence.Present
        SinkLook.Missing -> LinkPresence.Gone
        is SinkLook.Unknown -> LinkPresence.Unknown(look.why)
    }

    override suspend fun reconnect(): Reconnect {
        if (sinkIndex() != null) return Reconnect.LINKED
        val tried = shell.runKeepingFailure(listOf("bluetoothctl", "connect", mac))
        Diag.log(
            "speakers",
            "keeping $mac awake: relinking: ${tried.said.trim().lines().lastOrNull()}"
        )
        repeat(KEEP_TRIES) {
            if (sinkIndex() != null) return Reconnect.LINKED
            delay(pollMs)
        }
        return if (HOST_DOWN in tried.said.lowercase()) Reconnect.HOST_DOWN else Reconnect.FAILED
    }

    override suspend fun sendSignal(signal: KeepAwakeSignal): Boolean = shell.run(
        listOf(
            mpv, "--no-video", "--no-input-terminal", "--msg-level=all=warn", "--term-status-msg=", "--idle=no",
            "--audio-device=pulse/$sink", "--length=$SIGNAL_S", "av://lavfi:${signal.lavfi}",
        ),
    ) != null

    private sealed interface SinkLook {
        data class Found(val index: String) : SinkLook
        data object Missing : SinkLook
        data class Unknown(val why: String) : SinkLook
    }

    private suspend fun lookForSink(): SinkLook {
        val outcome = shell.runKeepingFailure(listOf("pactl", "list", "short", "sinks"))
        val listed = outcome.out
            ?: return SinkLook.Unknown(outcome.failure?.trim()?.takeLast(WHY_CHARS)?.ifEmpty { null } ?: NO_ANSWER)
        val index = listed.lines().map { it.split('\t') }.firstOrNull { it.getOrNull(1) == sink }?.firstOrNull()
        return if (index == null) SinkLook.Missing else SinkLook.Found(index)
    }

    private suspend fun sinkIndex(): String? = (lookForSink() as? SinkLook.Found)?.index

    private companion object {
        const val WHY_CHARS = 200
        const val NO_ANSWER = "pactl gave no answer"
        const val POLL_MS = 1_000L
        const val TRIES = 15
        const val KEEP_TRIES = 5
        const val SIGNAL_S = 2
        const val MS_PER_S = 1_000
        const val HOST_DOWN = "host is down"
    }
}

internal class SpeakerSource(
    private val shell: Shell,
    private val dir: java.io.File,
    private val locally: (label: String, url: String) -> String = { _, url -> url },
    private val switchedOnByHand: Set<String> = emptySet(),
    private val keepAwake: KeepAwakeSettings = KeepAwakeSettings.NONE,
    private val doneWith: (address: String) -> SoundCut? = { null },
) : TargetSource {
    private val discovery = BluezSpeakers(shell)

    private val linkDir: java.io.File =
        System.getenv("TOTUM_BT_LINK_DIR")?.let { java.io.File(it) } ?: java.io.File(dir.parentFile ?: dir, "bt-link")

    override suspend fun find(fresh: Boolean): List<FoundTarget> = discovery.find().map { found ->
        FoundTarget(found.speaker) {
            val byHand = found.speaker.id in switchedOnByHand || found.speaker.label.lowercase() in switchedOnByHand
            val window = keepAwake.windowFor(found.speaker.id, found.speaker.label)
            val player = MpvPlayer(
                found.speaker.id,
                dir,
                locally = locally,
                doneWith = doneWith,
                link = HostFileLinkProbe(java.io.File(linkDir, found.mac.uppercase().replace(':', '_') + ".txt")),
            )
            val link = BluezLink(found.mac, shell, switchedOnByHand = byHand, keepAwake = window != null)
            TargetKit(
                player,
                link,
                SpeakerVolume(found.speaker.id, BluezTransport(found.mac, shell), player),
                window?.let { KeepAwakeKeeper(found.speaker.id, it, link, keepAwake.signal) },
            )
        }
    }
}

internal fun speakersFromEnv(
    dir: java.io.File,
    locally: (label: String, url: String) -> String,
    doneWith: (address: String) -> SoundCut?,
    keepAwake: KeepAwakeSettings,
): SpeakerSource {
    val switchedOnByHand = System.getenv("TOTUM_SPEAKERS_SWITCHED_ON_BY_HAND").orEmpty()
        .split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    return SpeakerSource(SystemShell(), dir, locally, switchedOnByHand, keepAwake, doneWith)
}
