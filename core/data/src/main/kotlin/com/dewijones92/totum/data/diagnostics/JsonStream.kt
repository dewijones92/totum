package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.data.ask.state.StateJson
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToStream
import java.io.OutputStream

/** Writes one big JSON object a field and a row at a time, so that only the row being written is in memory. */
internal class JsonStream(private val out: OutputStream) {

    private var needsComma = false

    fun whole(fields: JsonStream.() -> Unit) = between('{', '}') { fields() }

    fun field(name: String, value: JsonElement) {
        startOf(name)
        write(value)
        needsComma = true
    }

    fun inside(name: String, fields: JsonStream.() -> Unit) {
        startOf(name)
        between('{', '}') { fields() }
    }

    fun rows(name: String, rows: Sequence<JsonElement>) {
        startOf(name)
        between('[', ']') {
            rows.forEach { row ->
                comma()
                write(row)
                needsComma = true
            }
        }
    }

    private fun startOf(name: String) {
        comma()
        write(JsonPrimitive(name))
        out.write(':'.code)
    }

    private fun comma() {
        if (needsComma) out.write(','.code)
        needsComma = false
    }

    private inline fun between(open: Char, close: Char, content: () -> Unit) {
        out.write(open.code)
        needsComma = false
        content()
        out.write(close.code)
        needsComma = true
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun write(value: JsonElement) = StateJson.encodeToStream(JsonElement.serializer(), value, out)
}
