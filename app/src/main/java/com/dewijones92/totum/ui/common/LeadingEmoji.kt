package com.dewijones92.totum.ui.common

internal fun String.startsWithEmoji(): Boolean =
    isNotEmpty() && Character.getType(codePointAt(0)) == Character.OTHER_SYMBOL.toInt()

internal fun reasonWithOneEmoji(reason: String, marked: (String) -> String): String =
    if (reason.startsWithEmoji()) reason else marked(reason)
