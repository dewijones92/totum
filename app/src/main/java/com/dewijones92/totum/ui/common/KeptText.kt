package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.dewijones92.totum.domain.CopyPlace

/** How much a line stands out: the copy in your hand most, one that is only somewhere else less, the rest not. */
internal enum class KeptLook { HERE, ELSEWHERE, QUIET }

/** One line saying where something is kept, [words] first. [place] is null when the line names no copy. */
internal data class KeptLine(
    val words: String,
    val place: CopyPlace? = null,
    val look: KeptLook = KeptLook.QUIET,
    val facts: String = "",
) {
    val text: String get() = listOf(words, facts).filter { it.isNotEmpty() }.joinToString(FACT_SEPARATOR)
}

@Composable
internal fun KeptText(
    lines: List<KeptLine>,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    if (lines.isEmpty()) return
    Column(modifier) { lines.forEach { KeptText(it, style) } }
}

/** Small labels are bold in this theme, and beside bold words the bold place would not stand out. */
@Composable
internal fun KeptText(line: KeptLine, style: TextStyle = MaterialTheme.typography.labelSmall) {
    Text(
        text = line.styled(),
        style = style.copy(fontWeight = minOf(style.fontWeight ?: FontWeight.Normal, FontWeight.Medium)),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(line.place.tag),
    )
}

/** The words for the place are bold as well as coloured, because colour is never the only sign. */
@Composable
internal fun KeptLine.styled(): AnnotatedString {
    val colour = when (look) {
        KeptLook.HERE -> MaterialTheme.colorScheme.primary
        KeptLook.ELSEWHERE -> MaterialTheme.colorScheme.onSurface
        KeptLook.QUIET -> return AnnotatedString(text)
    }
    return buildAnnotatedString {
        withStyle(SpanStyle(color = colour, fontWeight = FontWeight.Bold)) { append(words) }
        append(text.removePrefix(words))
    }
}

private val CopyPlace?.tag: String
    get() = when (this) {
        CopyPlace.PHONE -> PHONE_COPY_TAG
        CopyPlace.PI -> PI_COPY_TAG
        null -> NO_COPY_TAG
    }

const val PHONE_COPY_TAG = "copy-phone"
const val PI_COPY_TAG = "copy-pi"
const val NO_COPY_TAG = "copy-none"
