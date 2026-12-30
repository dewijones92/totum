package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.control.UpnpDevice
import com.dewijones92.totum.playback.cast.control.UpnpTime

internal class RendererServices(private val apps: OtherApps, private val sink: () -> String) {

    val all: List<RendererService> = listOf(transport(), rendering(), connections())

    private fun itemOf(sender: Sender): SentItem? = apps.held?.takeIf { it.sender.address == sender.address }?.item

    private fun transport() = RendererService(
        name = UpnpDevice.AV_TRANSPORT,
        variables = TRANSPORT_VARIABLES,
        actions = transportAnswers() + transportOrders(),
        tells = { sender -> listOf(LAST_CHANGE to lastChange("AVT", transportNow(sender))) },
    )

    private fun transportAnswers() = listOf(
        Action(
            "GetMediaInfo",
            takes = INSTANCE,
            gives = listOf(
                "NrTracks" to "NumberOfTracks",
                "MediaDuration" to "CurrentMediaDuration",
                "CurrentURI" to "AVTransportURI",
                "CurrentURIMetaData" to "AVTransportURIMetaData",
                "NextURI" to "NextAVTransportURI",
                "NextURIMetaData" to "NextAVTransportURIMetaData",
                "PlayMedium" to "PlaybackStorageMedium",
                "RecordMedium" to "RecordStorageMedium",
                "WriteStatus" to "RecordMediumWriteStatus",
            ),
        ) { call ->
            val item = itemOf(call.sender)
            listOf(tracks(), duration(), item?.url.orEmpty(), item?.metadata.orEmpty(), "", "", medium(), NOT, NOT)
        },
        Action(
            "GetTransportInfo",
            takes = INSTANCE,
            gives = listOf(
                "CurrentTransportState" to "TransportState",
                "CurrentTransportStatus" to "TransportStatus",
                "CurrentSpeed" to "TransportPlaySpeed",
            ),
        ) { listOf(apps.standing.transport.name, status(), "1") },
        Action(
            "GetPositionInfo",
            takes = INSTANCE,
            gives = listOf(
                "Track" to "CurrentTrack",
                "TrackDuration" to "CurrentTrackDuration",
                "TrackMetaData" to "CurrentTrackMetaData",
                "TrackURI" to "CurrentTrackURI",
                "RelTime" to "RelativeTimePosition",
                "AbsTime" to "AbsoluteTimePosition",
                "RelCount" to "RelativeCounterPosition",
                "AbsCount" to "AbsoluteCounterPosition",
            ),
        ) { call ->
            val item = itemOf(call.sender)
            val at = UpnpTime.format(apps.standing.positionMs)
            listOf(tracks(), duration(), item?.metadata.orEmpty(), item?.url.orEmpty(), at, at, NO_COUNT, NO_COUNT)
        },
        Action(
            "GetDeviceCapabilities",
            takes = INSTANCE,
            gives = listOf(
                "PlayMedia" to "PossiblePlaybackStorageMedia",
                "RecMedia" to "PossibleRecordStorageMedia",
                "RecQualityModes" to "PossibleRecordQualityModes",
            ),
        ) { listOf("NETWORK", NOT, NOT) },
        Action(
            "GetTransportSettings",
            takes = INSTANCE,
            gives = listOf("PlayMode" to "CurrentPlayMode", "RecQualityMode" to "CurrentRecordQualityMode"),
        ) { listOf("NORMAL", NOT) },
        Action(
            "GetCurrentTransportActions",
            takes = INSTANCE,
            gives = listOf("Actions" to "CurrentTransportActions"),
        ) { listOf(apps.standing.mayDo) },
    )

    private fun transportOrders() = listOf(
        Action(
            "SetAVTransportURI",
            takes = INSTANCE + listOf(
                "CurrentURI" to "AVTransportURI",
                "CurrentURIMetaData" to "AVTransportURIMetaData",
            ),
        ) { call ->
            apps.set(call.sender, SentItem.read(call.text("CurrentURI").trim(), call.text("CurrentURIMetaData")))
                .orElseDone()
        },
        Action("Play", takes = INSTANCE + ("Speed" to "TransportPlaySpeed")) { call ->
            val refusal = if (call.text("Speed").trim() == "1") apps.play(call.sender) else Refusal.SPEED
            refusal.orElseDone()
        },
        Action("Pause", takes = INSTANCE) { apps.pause(it.sender).orElseDone() },
        Action("Stop", takes = INSTANCE) { apps.stop(it.sender).orElseDone() },
        Action(
            "Seek",
            takes = INSTANCE + listOf("Unit" to "A_ARG_TYPE_SeekMode", "Target" to "A_ARG_TYPE_SeekTarget"),
        ) { call -> seek(call).orElseDone() },
        Action("Next", takes = INSTANCE) { Refusal.SEEK_TARGET.orElseDone() },
        Action("Previous", takes = INSTANCE) { Refusal.SEEK_TARGET.orElseDone() },
    )

    private fun seek(call: Call): Refusal? {
        val target = call.text("Target").trim()
        val toMs = when (call.text("Unit").trim()) {
            "REL_TIME", "ABS_TIME" -> UpnpTime.parse(target)
            "TRACK_NR" -> 0L.takeIf { target == "1" }
            else -> return Refusal.SEEK_MODE
        }
        val endMs = apps.standing.durationMs ?: Long.MAX_VALUE
        return if (toMs == null || toMs !in 0..endMs) Refusal.SEEK_TARGET else apps.seek(call.sender, toMs)
    }

    private fun transportNow(sender: Sender): List<Pair<String, String>> {
        val item = itemOf(sender)
        return listOf(
            "TransportState" to apps.standing.transport.name,
            "TransportStatus" to status(),
            "TransportPlaySpeed" to "1",
            "CurrentPlayMode" to "NORMAL",
            "NumberOfTracks" to tracks(),
            "CurrentTrack" to tracks(),
            "CurrentTrackDuration" to duration(),
            "CurrentMediaDuration" to duration(),
            "AVTransportURI" to item?.url.orEmpty(),
            "AVTransportURIMetaData" to item?.metadata.orEmpty(),
            "CurrentTrackURI" to item?.url.orEmpty(),
            "CurrentTrackMetaData" to item?.metadata.orEmpty(),
            "CurrentTransportActions" to apps.standing.mayDo,
        )
    }

    private fun status() = if (apps.standing.failed) "ERROR_OCCURRED" else "OK"

    private fun tracks() = if (apps.held == null) "0" else "1"

    private fun medium() = if (apps.held == null) "NONE" else "NETWORK"

    private fun duration() = UpnpTime.format(apps.standing.durationMs ?: 0)

    private fun rendering() = RendererService(
        name = UpnpDevice.RENDERING_CONTROL,
        variables = RENDERING_VARIABLES,
        actions = listOf(
            Action("ListPresets", INSTANCE, listOf("CurrentPresetNameList" to "PresetNameList")) { listOf(PRESET) },
            Action("SelectPreset", INSTANCE + ("PresetName" to "A_ARG_TYPE_PresetName")) { call ->
                val refusal = if (call.text("PresetName") == PRESET) {
                    apps.turn(call.sender) { mute(false) }
                } else {
                    Refusal.NO_TRANSITION
                }
                refusal.orElseDone()
            },
            Action("GetMute", INSTANCE + CHANNEL, listOf("CurrentMute" to "Mute")) { listOf(muted()) },
            Action("SetMute", INSTANCE + CHANNEL + ("DesiredMute" to "Mute")) { call ->
                val on = call.text("DesiredMute").trim().lowercase() in YES
                apps.turn(call.sender) { mute(on) }.orElseDone()
            },
            Action("GetVolume", INSTANCE + CHANNEL, listOf("CurrentVolume" to "Volume")) { listOf(volume()) },
            Action("SetVolume", INSTANCE + CHANNEL + ("DesiredVolume" to "Volume")) { call ->
                val percent = call.number("DesiredVolume").coerceIn(0, LOUDEST)
                apps.turn(call.sender) { set(percent) }.orElseDone()
            },
        ),
        tells = {
            val now = listOf("Volume" to volume(), "Mute" to muted())
            listOf(LAST_CHANGE to lastChange("RCS", now, channel = " channel=\"Master\""))
        },
    )

    private fun volume() = apps.loudness.percent.toString()

    private fun muted() = if (apps.loudness.muted) "1" else "0"

    private fun connections() = RendererService(
        name = UpnpDevice.CONNECTION_MANAGER,
        variables = CONNECTION_VARIABLES,
        actions = listOf(
            Action(
                "GetProtocolInfo",
                gives = listOf("Source" to "SourceProtocolInfo", "Sink" to "SinkProtocolInfo"),
            ) { listOf("", sink()) },
            Action(
                "GetCurrentConnectionIDs",
                gives = listOf("ConnectionIDs" to "CurrentConnectionIDs"),
            ) { listOf("0") },
            Action(
                "GetCurrentConnectionInfo",
                takes = listOf("ConnectionID" to "A_ARG_TYPE_ConnectionID"),
                gives = listOf(
                    "RcsID" to "A_ARG_TYPE_RcsID",
                    "AVTransportID" to "A_ARG_TYPE_AVTransportID",
                    "ProtocolInfo" to "A_ARG_TYPE_ProtocolInfo",
                    "PeerConnectionManager" to "A_ARG_TYPE_ConnectionManager",
                    "PeerConnectionID" to "A_ARG_TYPE_ConnectionID",
                    "Direction" to "A_ARG_TYPE_Direction",
                    "Status" to "A_ARG_TYPE_ConnectionStatus",
                ),
            ) { call ->
                if (call.number("ConnectionID") != 0) throw RefusedCall(Refusal.NO_CONNECTION)
                val mime = itemOf(call.sender)?.mime
                listOf("0", "0", mime?.let { "http-get:*:$it:*" }.orEmpty(), "", "-1", "Input", "OK")
            },
        ),
        tells = {
            listOf("SourceProtocolInfo" to "", "SinkProtocolInfo" to sink(), "CurrentConnectionIDs" to "0")
        },
    )

    private companion object {
        const val LAST_CHANGE = "LastChange"
        const val NOT = "NOT_IMPLEMENTED"
        const val NO_COUNT = "2147483647"
        const val PRESET = "FactoryDefaults"
        const val LOUDEST = 100
        val YES = setOf("1", "true", "yes")
        val INSTANCE = listOf(Action.INSTANCE to "A_ARG_TYPE_InstanceID")
        val CHANNEL = "Channel" to "A_ARG_TYPE_Channel"

        val TRANSPORT_VARIABLES = listOf(
            Variable("TransportState", allowed = Transport.entries.map { it.name }),
            Variable("TransportStatus", allowed = listOf("OK", "ERROR_OCCURRED")),
            Variable("TransportPlaySpeed", allowed = listOf("1")),
            Variable("PlaybackStorageMedium", allowed = listOf("NONE", "NETWORK")),
            Variable("RecordStorageMedium", allowed = listOf(NOT)),
            Variable("PossiblePlaybackStorageMedia"),
            Variable("PossibleRecordStorageMedia"),
            Variable("PossibleRecordQualityModes"),
            Variable("CurrentPlayMode", allowed = listOf("NORMAL")),
            Variable("CurrentRecordQualityMode", allowed = listOf(NOT)),
            Variable("RecordMediumWriteStatus", allowed = listOf(NOT)),
            Variable("NumberOfTracks", "ui4", upTo = 1),
            Variable("CurrentTrack", "ui4", upTo = 1),
            Variable("CurrentTrackDuration"),
            Variable("CurrentMediaDuration"),
            Variable("CurrentTrackMetaData"),
            Variable("CurrentTrackURI"),
            Variable("AVTransportURI"),
            Variable("AVTransportURIMetaData"),
            Variable("NextAVTransportURI"),
            Variable("NextAVTransportURIMetaData"),
            Variable("RelativeTimePosition"),
            Variable("AbsoluteTimePosition"),
            Variable("RelativeCounterPosition", "i4"),
            Variable("AbsoluteCounterPosition", "i4"),
            Variable("CurrentTransportActions"),
            Variable(LAST_CHANGE, isTold = true),
            Variable("A_ARG_TYPE_SeekMode", allowed = listOf("TRACK_NR", "REL_TIME", "ABS_TIME")),
            Variable("A_ARG_TYPE_SeekTarget"),
            Variable("A_ARG_TYPE_InstanceID", "ui4"),
        )

        val RENDERING_VARIABLES = listOf(
            Variable("PresetNameList"),
            Variable("Mute", "boolean"),
            Variable("Volume", "ui2", upTo = LOUDEST),
            Variable(LAST_CHANGE, isTold = true),
            Variable("A_ARG_TYPE_Channel", allowed = listOf("Master")),
            Variable("A_ARG_TYPE_InstanceID", "ui4"),
            Variable("A_ARG_TYPE_PresetName", allowed = listOf(PRESET)),
        )

        val CONNECTION_VARIABLES = listOf(
            Variable("SourceProtocolInfo", isTold = true),
            Variable("SinkProtocolInfo", isTold = true),
            Variable("CurrentConnectionIDs", isTold = true),
            Variable("A_ARG_TYPE_ConnectionStatus", allowed = listOf("OK", "Unknown")),
            Variable("A_ARG_TYPE_ConnectionManager"),
            Variable("A_ARG_TYPE_Direction", allowed = listOf("Input", "Output")),
            Variable("A_ARG_TYPE_ProtocolInfo"),
            Variable("A_ARG_TYPE_ConnectionID", "i4"),
            Variable("A_ARG_TYPE_AVTransportID", "i4"),
            Variable("A_ARG_TYPE_RcsID", "i4"),
        )
    }
}
