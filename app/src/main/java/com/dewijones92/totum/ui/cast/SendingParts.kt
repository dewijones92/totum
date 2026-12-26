package com.dewijones92.totum.ui.cast

import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.pictureHeightName
import com.dewijones92.totum.domain.plainName
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Fetched
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Plays
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Tried

/** The parts of the open card below its steps. A part with nothing to say is left out. */
internal fun SendingWords.parts(sending: Sending): List<CardPart> = CardParts(this, sending).all()

/** One reading of the card, from top to bottom: a technical word is explained where it comes first. */
private class CardParts(private val words: SendingWords, private val sending: Sending) {

    private val device = sending.to.name
    private val explained = HashSet<String>()

    fun all(): List<CardPart> = listOfNotNull(
        CardPart(words.text(R.string.sending_what), whatIsSent()).takeIf { sending.itemId != null },
        CardPart(words.text(R.string.sending_device), theDevice(sending.to)),
        CardPart(words.text(R.string.sending_tried), sending.tried.map(::tried)).takeIf { it.lines.isNotEmpty() },
        CardPart(words.text(R.string.sending_without), without()).takeIf { it.lines.isNotEmpty() },
    )

    private fun whatIsSent(): List<String> = listOfNotNull(
        words.text(R.string.sending_picture, part(sending.picture)),
        words.text(R.string.sending_sound, part(sending.sound)),
        words.text(sending.from.wording()),
        sending.fetched?.let(::fetched),
    )

    private fun part(part: Part): String = when (part) {
        is Part.Sent -> sent(part)
        is Part.LeftOut -> {
            val what = part.what?.let(::shape)
            val notSent = if (what == null) {
                words.text(R.string.sending_part_left_out)
            } else {
                words.text(R.string.sending_part_left_out_shape, what)
            }
            "$notSent ${words.why(part.why, device, withAdvice = true)}"
        }
        Part.NotThere -> words.text(R.string.sending_part_none)
        Part.Unknown -> words.text(R.string.sending_part_unknown)
    }

    private fun sent(part: Part.Sent): String {
        val what = shape(part.what) ?: words.text(R.string.sending_shape_unknown)
        val how = when (val made = part.made) {
            Made.AsItIs -> words.text(R.string.sending_made_as_it_is, what)
            is Made.Repackaged -> repackaged(what, made.to)
            is Made.Converted -> converted(what, made)
            Made.Unknown -> words.text(R.string.sending_made_unknown, what)
        }
        val now = part.heightNow?.let { words.text(R.string.sending_height_now, pictureHeightName(it)) }
        return listOfNotNull(how, now).joinToString(" ")
    }

    private fun repackaged(what: String, to: String?): String =
        if (to == null) {
            words.text(R.string.sending_made_repackaged, what)
        } else {
            words.text(R.string.sending_made_repackaged_to, what, to)
        }

    private fun converted(what: String, made: Made.Converted): String {
        val before = shape(made.from)
        val change = if (before == null) {
            words.text(R.string.sending_made_converted, what)
        } else {
            words.text(R.string.sending_made_converted_from, what, before)
        }
        return "$change ${words.why(made.why, device)}"
    }

    private fun fetched(so: Fetched): String {
        val far = formatBytes(so.bytes)
        val speed = so.bitsPerSecond ?: return words.text(R.string.sending_fetched, far)
        return words.text(R.string.sending_fetched_at, far, oneDecimal(speed / BITS_PER_MEGABIT))
    }

    private fun theDevice(to: Receiver): List<String> = listOfNotNull(
        words.text(R.string.sending_device_name, to.name),
        to.model?.let { words.text(R.string.sending_device_model, it) },
        to.app?.let { app ->
            to.version?.let { words.text(R.string.sending_device_app_version, app, it) }
                ?: words.text(R.string.sending_device_app, app)
        },
        words.text(to.way.wording()),
        plays(to.plays),
    )

    private fun plays(plays: Plays): String = when (plays) {
        is Plays.SaidByIt -> known(R.string.sending_plays_said, plays.shapes)
        is Plays.KnownForTheModel -> known(R.string.sending_plays_model, plays.shapes)
        is Plays.Guessed -> known(R.string.sending_plays_guess, plays.shapes)
        Plays.Unknown -> words.text(R.string.sending_plays_unknown)
    }

    private fun known(@StringRes how: Int, shapes: List<Shape>): String {
        val list = shapes.mapNotNull { shape ->
            val kind = shape.codec?.let(::format) ?: shape.container ?: return@mapNotNull null
            shape.height?.let { words.text(R.string.sending_up_to, kind, pictureHeightName(it)) } ?: kind
        }
        return if (list.isEmpty()) words.text(R.string.sending_plays_unknown) else words.text(how, list.joinToString())
    }

    private fun tried(before: Tried): String {
        val what = (before.picture as? Part.Sent)?.let { shape(it.what) }
            ?: words.text(R.string.sending_shape_unknown)
        val dropped = before.afterMs
            ?.let { words.text(R.string.sending_tried_after, what, words.duration(it)) }
            ?: words.text(R.string.sending_tried_dropped, what)
        return "$dropped ${words.why(before.why, device)}"
    }

    private fun without(): List<String> = sending.without.map {
        words.text(R.string.sending_without_line, words.text(it.extra.wording()), words.why(it.why, device))
    }

    /** Null when nothing about it is known. */
    private fun shape(shape: Shape): String? = listOfNotNull(
        shape.height?.let(::pictureHeightName),
        shape.codec?.let(::format) ?: shape.container,
    ).joinToString(" ").ifEmpty { null }

    private fun format(codec: String): String {
        val name = VideoCodecFamily.entries.firstOrNull { it.name == codec }?.plainName ?: codec
        val meaning = MEANINGS[name]?.takeIf { explained.add(name) } ?: return name
        return words.text(R.string.sending_explained, name, words.text(meaning))
    }

    private companion object {
        const val BITS_PER_MEGABIT = 1_000_000.0
        val MEANINGS = mapOf(
            "H.264" to R.string.sending_means_avc,
            "HEVC" to R.string.sending_means_hevc,
            "AV1" to R.string.sending_means_av1,
            "VP9" to R.string.sending_means_vp9,
            "AAC" to R.string.sending_means_aac,
        )
    }
}

@StringRes
private fun ComesFrom.wording(): Int = when (this) {
    ComesFrom.PHONE -> R.string.sending_from_phone
    ComesFrom.PI -> R.string.sending_from_pi
    ComesFrom.INTERNET -> R.string.sending_from_internet
    ComesFrom.UNKNOWN -> R.string.sending_from_unknown
}
