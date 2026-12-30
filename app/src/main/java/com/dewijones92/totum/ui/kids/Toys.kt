package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Words

internal class Toys(private val travels: Travels) {
    fun spoken(word: String): String = Words.written(travels.clip(word))

    fun plays(word: String?, noise: Noise) =
        if (word == null) travels.sounds(noise) else travels.say(word, after = noise)
}

internal val LocalToys = compositionLocalOf<Toys?> { null }

@Composable
internal fun StaysToPlayWith(done: Boolean, travels: Travels, content: @Composable () -> Unit) {
    val toys = remember(travels) { Toys(travels) }
    CompositionLocalProvider(LocalToys provides toys.takeIf { done }, content = content)
}

@Composable
internal fun Modifier.toy(word: String?, noise: Noise = Noise.POP, onTouch: () -> Unit): Modifier {
    val toys = LocalToys.current ?: return this
    val spoken = word?.let(toys::spoken)
    return this
        .testTag(KIDS_TOY_TAG)
        .semantics { if (spoken != null) contentDescription = spoken }
        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
            onTouch()
            toys.plays(word, noise)
        }
}

internal fun wordOf(drawn: String): String? = WORDS[drawn]

private val WORDS: Map<String, String> by lazy {
    Words.all.asReversed().flatMap { word -> word.pictures.map { it to word.id.value } }.toMap()
}
internal const val KIDS_TOY_TAG = "kids-toy"
