package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

internal class Kodi(
    override val name: String,
    private val screen: (File) -> Unit,
    override val gaps: List<Gap>,
) : Receiver {
    override val description = wanted("TOTUM_RECEIVER_DESCRIPTION")

    private val rpc = wanted("TOTUM_KODI_RPC")

    override fun screenshot(to: File) = screen(to)

    override fun seen(): Seen {
        val player = (asked("Player.GetActivePlayers", "{}") as JsonArray).firstOrNull()?.jsonObject
            ?: return Seen(Shows.NOTHING, null, 0)
        val labels = asked("XBMC.GetInfoLabels", """{"labels":["$TIME","$TITLE","$CODEC"]}""").jsonObject
            .mapValues { it.value.jsonPrimitive.contentOrNull.orEmpty() }
        val shows = when (player["type"]?.jsonPrimitive?.contentOrNull) {
            "video" -> if (labels[CODEC].isNullOrEmpty()) Shows.NOTHING else Shows.FILM
            "audio" -> Shows.SONG
            "picture" -> Shows.PHOTO
            else -> Shows.NOTHING
        }
        return Seen(shows, labels[TITLE], milliseconds(labels[TIME].orEmpty()))
    }

    private fun asked(method: String, params: String): JsonElement = Json.parseToJsonElement(
        JdkUpnpHttp().post(
            rpc,
            mapOf("Content-Type" to "application/json"),
            """{"jsonrpc":"2.0","id":1,"method":"$method","params":$params}""",
        ).body,
    ).jsonObject.getValue("result")

    private fun milliseconds(time: String): Long =
        time.split(':').mapNotNull { it.toLongOrNull() }.fold(0L) { sum, part -> sum * SIXTY + part } * SECOND

    private companion object {
        const val TIME = "Player.Time(hh:mm:ss)"
        const val TITLE = "Player.Title"
        const val CODEC = "VideoPlayer.VideoCodec"
        const val SIXTY = 60
        const val SECOND = 1_000
    }
}
