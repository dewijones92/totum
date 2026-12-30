package com.dewijones92.totum.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import com.dewijones92.totum.karaoke.SungLine
import com.dewijones92.totum.karaoke.SungPart

/**
 * The line that is sung and the one after it, as large as fits every line of the song (ADR 321). A line keeps its
 * place, above or below, until the one after it has begun, so nothing moves under the singer's eyes.
 */
@Composable
internal fun SungLines(lines: List<SungLine>, place: SungPlace, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer(cacheSize = 0)
        val density = LocalDensity.current
        val room = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight / LINES_AT_ONCE)
        val letters = remember(lines, room, density) { SungLetters(measurer, density, room, lines) }
        val now = place.line
        Column(Modifier.fillMaxSize()) {
            val (above, below) = if (now % LINES_AT_ONCE == 0) now to now + 1 else now + 1 to now
            listOf(above, below).forEach { index ->
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    lines.getOrNull(index)?.let { OneLine(it, letters, place.takeIf { index == now }) }
                }
            }
        }
    }
}

/** [place] is null for the line that is still to come. */
@Composable
private fun OneLine(line: SungLine, letters: SungLetters, place: SungPlace?) {
    val laid = remember(line, letters) { letters.lay(line) }
    val waiting = MaterialTheme.colorScheme.onSurface
    val sung = MaterialTheme.colorScheme.primary
    val size = with(LocalDensity.current) { laid.text.size.run { width.toDp() to height.toDp() } }
    Canvas(
        Modifier.size(size.first, size.second).testTag(SUNG_LINE_TAG).semantics(mergeDescendants = true) {
            contentDescription = line.text
            selected = place != null
        },
    ) {
        draw(laid, waiting, sung, place?.sung ?: 0f)
    }
}

private fun DrawScope.draw(line: LaidLine, waiting: Color, sung: Color, parts: Float) {
    draw(line, waiting)
    val edge = line.edgeAt(parts) ?: return
    if (edge.top > 0) clipRect(bottom = edge.top) { draw(line, sung) }
    clipRect(left = edge.left, right = edge.right, top = edge.top, bottom = edge.bottom) { draw(line, sung) }
}

private fun DrawScope.draw(line: LaidLine, color: Color) {
    drawText(line.text, color)
    line.readings.forEach { (text, at) -> drawText(text, color, at) }
}

/** What of the last row with some colour has it; the rows above it have it whole. */
internal data class Edge(val left: Float, val top: Float, val right: Float, val bottom: Float)

internal class LaidLine(
    val text: TextLayoutResult,
    private val places: List<IntRange>,
    val readings: List<Pair<TextLayoutResult, Offset>>,
) {
    /** Null while nothing is sung. */
    fun edgeAt(parts: Float): Edge? {
        if (parts <= 0f) return null
        val width = text.size.width.toFloat()
        val height = text.size.height.toFloat()
        val place = places.getOrNull(parts.toInt()) ?: return Edge(0f, 0f, width, height)
        val letters = (parts - parts.toInt()) * place.count()
        val letter = place.first + letters.toInt().coerceAtMost(place.count() - 1)
        val share = letters - (letter - place.first)
        val box = text.getBoundingBox(letter)
        val row = text.getLineForOffset(letter)
        val fromTheRight = text.getBidiRunDirection(letter) == ResolvedTextDirection.Rtl
        return Edge(
            left = if (fromTheRight) box.right - box.width * share else 0f,
            top = text.getLineTop(row),
            right = if (fromTheRight) width else box.left + box.width * share,
            bottom = text.getLineBottom(row),
        )
    }
}

/** One size of letters for the whole song: the largest at which its longest line fits and no word is broken. */
internal class SungLetters(
    private val measurer: TextMeasurer,
    private val density: Density,
    private val room: Constraints,
    lines: List<SungLine>,
) {
    private val sizePx: Float = lines.fold(room.maxHeight * LARGEST) { size, line ->
        generateSequence(size) { it * SMALLER }.first { it < SMALLEST_PX || fits(line, it) }
    }

    private fun fits(line: SungLine, sizePx: Float): Boolean {
        val laid = measure(line, sizePx)
        return laid.size.height <= room.maxHeight && laid.multiParagraph.minIntrinsicWidth <= room.maxWidth
    }

    fun lay(line: SungLine): LaidLine {
        val text = measure(line, sizePx)
        val places = line.places()
        val readings = line.parts.zip(places).mapNotNull { (part, place) ->
            part.reading?.let { reading ->
                val said = measurer.measure(reading, style(sizePx * READING_SIZE), softWrap = false, density = density)
                val from = text.getBoundingBox(place.first)
                val middle = (from.left + text.getBoundingBox(place.last).right) / 2
                said to Offset(middle - said.size.width / 2f, text.getLineTop(text.getLineForOffset(place.first)))
            }
        }
        return LaidLine(text, places, readings)
    }

    private fun measure(line: SungLine, sizePx: Float): TextLayoutResult {
        val rows = if (line.parts.any { it.reading != null }) ROW_WITH_READING else ROW
        val style = style(sizePx).copy(
            lineHeight = rows.em,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None),
            lineBreak = LineBreak.Heading,
            textAlign = TextAlign.Center,
        )
        return measurer.measure(
            text = line.written(),
            style = style,
            constraints = Constraints(minWidth = room.maxWidth, maxWidth = room.maxWidth),
            density = density,
        )
    }

    private fun style(sizePx: Float) =
        TextStyle(fontSize = with(density) { sizePx.toSp() }, fontWeight = FontWeight.Bold)
}

private fun SungLine.written(): AnnotatedString = buildAnnotatedString {
    parts.forEach { part ->
        if (part.pauseBefore) append(PAUSE)
        withStyle(SpanStyle(letterSpacing = part.roomForReading().em)) { append(part.text) }
        if (part.spaceAfter) append(' ')
    }
}

/** Where each part stands in [written]. */
private fun SungLine.places(): List<IntRange> {
    var at = 0
    return parts.map { part ->
        if (part.pauseBefore) at += PAUSE.length
        val place = at until at + part.text.length
        at += part.text.length + if (part.spaceAfter) 1 else 0
        place
    }
}

/** A long reading is wider than its character, and must not run into the next one. */
private fun SungPart.roomForReading(): Float {
    val needed = (reading?.length ?: return 0f) * READING_LETTER + READING_GAP
    return ((needed - text.length) / text.length).coerceAtLeast(0f)
}

internal const val SUNG_LINE_TAG = "sung-line"
private const val LINES_AT_ONCE = 2
private const val PAUSE = "\u2002"

/** The first size that is tried, as a share of the height one line may have. */
private const val LARGEST = 0.5f
private const val SMALLER = 0.92f
private const val SMALLEST_PX = 8f
private const val ROW = 1.2f
private const val ROW_WITH_READING = 1.7f
private const val READING_SIZE = 0.37f

/** The width of one letter of a reading, as a share of the size of the character below it. */
private const val READING_LETTER = 0.22f
private const val READING_GAP = 0.14f
