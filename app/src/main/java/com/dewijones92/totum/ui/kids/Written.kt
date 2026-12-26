@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Reading
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTagEdge

internal class Written(settings: KidsSettings = KidsSettings(), val saying: State<Clip?> = mutableStateOf(null)) {
    private val reading = settings.reading
    val shown = settings.written

    fun high(language: Language): Float = when {
        !shown -> 0f
        language == Language.MANDARIN && reading != Reading.NONE -> WITH_A_READING
        else -> WORD_ALONE
    }

    fun readingOf(clip: Clip): String? = reading.of(clip)
}

internal val LocalWritten = compositionLocalOf { Written() }

internal val Language.letters: LocaleList
    get() = when (this) {
        Language.MANDARIN -> LocaleList("zh-Hant-TW")
        Language.WELSH -> LocaleList("cy-GB")
        Language.ENGLISH -> LocaleList("en-GB")
    }

private class Lines(val word: TextLayoutResult, val reading: TextLayoutResult?)

@Composable
internal fun NameTag(
    clip: Clip,
    modifier: Modifier = Modifier,
    grows: Float = GROWS,
    middle: Boolean = true,
    lights: Boolean = true,
) {
    val written = LocalWritten.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val lines = remember(clip, written, measurer) { measurer.lines(clip, written.readingOf(clip)) }
    val said = lights && written.saying.value == clip
    val large by animateFloatAsState(
        if (said) 1f else 0f,
        spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow),
        label = "the word grows",
    )
    val lit by animateFloatAsState(if (said) 1f else 0f, tween(LIGHTS_MS), label = "the word lights up")
    Spacer(
        modifier
            .testTag("$KIDS_WORD_TAG${clip.key}")
            .graphicsLayer {
                scaleX = 1f + large * grows
                scaleY = scaleX
                transformOrigin = TransformOrigin(0.5f, 0f)
            }
            .drawBehind { tag(lines, lit, middle) },
    )
}

private fun TextMeasurer.lines(clip: Clip, reading: String?): Lines = Lines(
    word = measure(Words.written(clip), WORD.copy(localeList = clip.language.letters), softWrap = false),
    reading = reading?.let { measure(it, READING.copy(localeList = clip.language.letters), softWrap = false) },
)

private fun DrawScope.tag(lines: Lines, lit: Float, middle: Boolean) {
    val wordHigh = size.height * if (lines.reading == null) 0.93f else 0.58f
    val readingHigh = size.height * 0.93f - wordHigh
    val text = maxOf(lines.word.wideAt(wordHigh), lines.reading?.wideAt(readingHigh) ?: 0f)
    val wide = (text + size.height * 0.5f).coerceIn(size.height * 1.4f, maxOf(size.width, size.height * 1.4f))
    val round = CornerRadius(size.height * 0.36f)
    val edge = Rect(Offset(if (middle) center.x - wide / 2 else 0f, 0f), Size(wide, size.height))
    drawRoundRect(lerp(KidsTagEdge, KidsInk, lit * 0.4f), edge.topLeft, edge.size, round)
    val paper = edge.deflate(size.height * 0.035f)
    drawRoundRect(lerp(KidsLight, KidsSun, lit), paper.topLeft, paper.size, round)
    val left = edge.left + size.height * 0.2f
    val line = wide - size.height * 0.4f
    drawName(lines.word, Rect(Offset(left, paper.top), Size(line, wordHigh)))
    lines.reading?.let { drawName(it, Rect(Offset(left, paper.top + wordHigh), Size(line, readingHigh))) }
}

private fun TextLayoutResult.wideAt(high: Float): Float = size.width * high / size.height

internal const val KIDS_WORD_TAG = "kids-word-"
internal const val GROWS = 0.13f
private const val LIGHTS_MS = 120
private const val WORD_ALONE = 0.23f
private const val WITH_A_READING = 0.33f
private val WORD = TextStyle(color = KidsInk, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
private val READING = TextStyle(color = KidsInk, fontSize = 40.sp, fontWeight = FontWeight.Medium)
