package com.dewijones92.totum.ui.common

internal fun String.startsWithEmoji(): Boolean {
    if (isEmpty()) return false
    val first = codePointAt(0)
    if (Character.getType(first) == Character.OTHER_SYMBOL.toInt()) return true
    val next = Character.charCount(first)
    return next < length && codePointAt(next) == EMOJI_PRESENTATION_SELECTOR
}

internal fun reasonWithOneEmoji(reason: String, marked: (String) -> String): String =
    if (reason.startsWithEmoji()) reason else marked(reason)

private const val EMOJI_PRESENTATION_SELECTOR = 0xFE0F
