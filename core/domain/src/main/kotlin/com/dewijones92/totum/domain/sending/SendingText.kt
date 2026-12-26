package com.dewijones92.totum.domain.sending

import com.dewijones92.totum.domain.PhoneMediaIds
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic

/**
 * A [Sending] as text, for the way from the player to the screen and from the Pi to a phone. Phone, Pi and TV are
 * updated at different times, so what a reader does not know yet becomes "unknown" and the rest is still read.
 */
public object SendingText {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        serializersModule = SerializersModule {
            polymorphic(Plays::class) { defaultDeserializer { Plays.Unknown.serializer() } }
            polymorphic(Part::class) { defaultDeserializer { Part.Unknown.serializer() } }
            polymorphic(Made::class) { defaultDeserializer { Made.Unknown.serializer() } }
            polymorphic(StepState::class) { defaultDeserializer { StepState.Unknown.serializer() } }
        }
    }

    public fun write(sending: Sending): String = json.encodeToString(Sending.serializer(), sending)

    /** Null when it is no [Sending] at all. */
    public fun read(text: String): Sending? = try {
        json.decodeFromString(Sending.serializer(), text)
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** One line for the log and a report: the same facts as on the card. */
public fun Sending.inOneLine(): String = buildString {
    append("${itemId?.withoutItsPath() ?: "no item"} to \"${to.name}\" over ${to.way} ")
    append("[model=${to.model ?: "?"}]: ")
    append(steps.joinToString(", ") { "${it.kind} ${it.state.inShort()}" })
    append("; picture ${picture.inShort()}; sound ${sound.inShort()}; from $from")
    fetched?.let { append("; fetched ${it.bytes}B at ${it.bitsPerSecond ?: "?"}bit/s") }
    playedAfterMs?.let { append("; played after ${it}ms") }
    if (tried.isNotEmpty()) append("; tried before: ${tried.joinToString { it.inShort() }}")
    if (without.isNotEmpty()) append("; without: ${without.joinToString { "${it.extra} (${it.why.inShort()})" }}")
}

/** The id of a phone's file has the path in it, in Base64. What comes before that still finds the item in the log. */
private fun String.withoutItsPath(): String {
    val (kind, key) = PhoneMediaIds.parse(this) ?: return this
    return PhoneMediaIds.id(kind, PhoneMediaIds.refOf(key)).value
}

private fun StepState.inShort(): String = when (this) {
    StepState.Waiting -> "waits"
    is StepState.Going -> "goes on${percent?.let { " $it%" }.orEmpty()}"
    is StepState.Done -> "done${tookMs?.let { " in ${it}ms" }.orEmpty()}"
    is StepState.Hangs -> "HANGS (usually ${usuallyMs?.let { "${it}ms" } ?: "?"})"
    is StepState.Failed -> "FAILED${afterMs?.let { " after ${it}ms" }.orEmpty()} (${why.inShort()})"
    StepState.NotNeeded -> "not needed"
    is StepState.CannotSee -> "cannot be seen ($why)"
    StepState.Unknown -> "?"
}

private fun Part.inShort(): String = when (this) {
    is Part.Sent -> "${what.inShort()} ${made.inShort()}${heightNow?.let { ", now ${it}p" }.orEmpty()}"
    is Part.LeftOut -> "left out${what?.let { " ${it.inShort()}" }.orEmpty()} (${why.inShort()})"
    Part.NotThere -> "none"
    Part.Unknown -> "?"
}

private fun Made.inShort(): String = when (this) {
    Made.AsItIs -> "as it is"
    is Made.Repackaged -> "repackaged ${from ?: "?"}->${to ?: "?"}"
    is Made.Converted -> "converted from ${from.inShort()} (${why.inShort()})"
    Made.Unknown -> "made ?"
}

private fun Shape.inShort(): String =
    listOfNotNull(codec, container, height?.let { "${it}p" }, channels?.let { "${it}ch" })
        .joinToString("/").ifEmpty { "?" }

private fun Why.inShort(): String = "$reason${said?.let { ": $it" }.orEmpty()}"

private fun Tried.inShort(): String =
    "picture ${picture.inShort()}, sound ${sound.inShort()}, dropped after ${afterMs ?: "?"}ms (${why.inShort()})"
