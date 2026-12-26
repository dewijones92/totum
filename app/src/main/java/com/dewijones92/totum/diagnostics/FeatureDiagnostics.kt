package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.data.morning.MorningState
import com.dewijones92.totum.data.spoiler.ShieldState
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.inOneLine
import com.dewijones92.totum.jobs.LastRun
import com.dewijones92.totum.targets.DeviceMark
import com.dewijones92.totum.targets.DeviceMarkState
import com.dewijones92.totum.targets.stillToCome

@Suppress("LongParameterList")
internal fun featureDiagnostics(
    morning: MorningState,
    shield: ShieldState,
    signedInToHome: Boolean,
    jobs: Map<String, LastRun>,
    targets: List<TargetState>,
    nowMs: Long,
    deviceMarks: Map<String, DeviceMark> = emptyMap(),
    sending: Sending? = null,
): Map<String, String> = buildMap {
    put("morning.digestOn", morning.digest.toString())
    put("morning.forYouOn", morning.forYou.toString())
    put("morning.overnightSummariesOn", morning.overnightSummaries.toString())
    put("morning.inbox", morning.inbox.size.toString())
    put("morning.inboxGroups", morning.inbox.map { it.group }.distinct().joinToString().ifEmpty { "none" })
    put("morning.lastDigestAtMs", morning.lastDigestAt.toString())
    put("morning.picksRemembered", morning.picked.size.toString())
    put("spoiler.channels", shield.channels.joinToString { it.name }.ifEmpty { "none" })
    put("spoiler.safeTitlesKnown", shield.safe.size.toString())
    put("spoiler.neutralOnly", shield.safe.values.count { it.spoils }.toString())
    put("spoiler.revealedByHand", shield.revealed.size.toString())
    put("spoiler.canWriteSafeTitles", signedInToHome.toString())
    jobs.toSortedMap().forEach { (name, run) ->
        val ago = (nowMs - run.ranAtMs) / MS_PER_MINUTE
        put("job.$name", "${if (run.succeeded) "ok" else "FAILED"} $ago min ago: ${run.detail.ifEmpty { "-" }}")
    }
    put("targets.count", targets.size.toString())
    targets.forEach { state ->
        put(
            "targets.${state.target.id}",
            "${state.target.label} linked=${state.linked} playing=${state.playing} " +
                "entries=${state.entries.size} stillToCome=${state.stillToCome().size} " +
                "problem=${state.problem ?: "none"}",
        )
        state.sending?.let { put("targets.${state.target.id}.sending", it.inOneLine()) }
    }
    put("cast.sending", sending?.inOneLine() ?: "nothing is sent from this phone")
    putDeviceMarks(deviceMarks)
}

private fun MutableMap<String, String>.putDeviceMarks(marks: Map<String, DeviceMark>) {
    val byState = marks.values.groupingBy { it.state }.eachCount()
    put("deviceMarks.count", marks.size.toString())
    put(
        "deviceMarks.byState",
        DeviceMarkState.entries.joinToString(" ") { "${it.name.lowercase()}=${byState[it] ?: 0}" },
    )
    marks.entries.take(DEVICE_MARKS_LISTED).forEach { (itemId, mark) ->
        put("deviceMarks.item.$itemId", "${mark.state.name.lowercase()} on ${mark.deviceId} at=${mark.positionMs}ms")
    }
}

private const val MS_PER_MINUTE = 60_000L
private const val DEVICE_MARKS_LISTED = 12
