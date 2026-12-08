package com.dewijones92.totum.cli.serve.speakers

import com.dewijones92.totum.common.Diag
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel

internal class MpvIpc(private val id: String, private val socket: File, private val running: () -> Boolean) {

    class Reply(val error: String, val data: JsonElement?) {
        val succeeded: Boolean get() = error == SUCCESS
    }

    fun exchange(vararg command: JsonElement): Reply? {
        if (!running() || !socket.exists()) return null
        return try {
            SocketChannel.open(StandardProtocolFamily.UNIX).use { channel ->
                channel.connect(UnixDomainSocketAddress.of(socket.toPath()))
                val request = buildJsonObject { put("command", JsonArray(command.toList())) }.toString() + "\n"
                channel.write(ByteBuffer.wrap(request.toByteArray()))
                answerOf(channel)
            }
        } catch (e: IOException) {
            Diag.warn("speakers", "$id: mpv did not answer ${command.firstOrNull()}: $e")
            null
        }
    }

    fun property(name: String): JsonElement? = exchange(JsonPrimitive("get_property"), JsonPrimitive(name))?.data

    fun set(name: String, value: JsonPrimitive) {
        val reply = exchange(JsonPrimitive("set_property"), JsonPrimitive(name), value)
        if (reply?.succeeded == true) return
        Diag.warn(
            "speakers",
            "dewidebug $id: mpv did not take $name=${value.content} " +
                "[${reply?.let { "it answered \"${it.error}\"" } ?: "no answer"}]",
        )
    }

    private fun answerOf(channel: SocketChannel): Reply? {
        channel.configureBlocking(false)
        Selector.open().use { selector ->
            channel.register(selector, SelectionKey.OP_READ)
            val buffer = ByteBuffer.allocate(BUFFER)
            val text = StringBuilder()
            val deadline = System.currentTimeMillis() + ANSWER_MS
            var open = true
            while (open && System.currentTimeMillis() < deadline && selector.select(ANSWER_MS) > 0) {
                selector.selectedKeys().clear()
                buffer.clear()
                val read = channel.read(buffer)
                open = read >= 0
                if (open) text.append(String(buffer.array(), 0, read))
                val answer = text.lines().mapNotNull { line ->
                    runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull()
                }.firstOrNull { "error" in it }
                if (answer != null) {
                    return Reply(answer["error"]?.jsonPrimitive?.contentOrNull.orEmpty(), answer["data"])
                }
            }
        }
        return null
    }

    private companion object {
        const val ANSWER_MS = 500L
        const val BUFFER = 4_096
        const val SUCCESS = "success"
    }
}
