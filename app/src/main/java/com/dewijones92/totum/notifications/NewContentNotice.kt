package com.dewijones92.totum.notifications

import android.os.Bundle

internal data class NewContentNotice(val count: Int, val ids: List<String>, val lines: List<String>) {

    fun toExtras(): Bundle = Bundle().apply {
        putInt(COUNT, count)
        putStringArray(IDS, ids.toTypedArray())
        putStringArray(LINES, lines.toTypedArray())
    }

    companion object {
        const val MAX_LINES = 5
        const val MAX_IDS = 200
        private const val COUNT = "totum.newContent.count"
        private const val IDS = "totum.newContent.ids"
        private const val LINES = "totum.newContent.lines"

        fun from(extras: Bundle?): NewContentNotice? {
            val count = extras?.getInt(COUNT, 0)?.takeIf { it > 0 } ?: return null
            return NewContentNotice(
                count,
                extras.getStringArray(IDS).orEmpty().toList(),
                extras.getStringArray(LINES).orEmpty().toList(),
            )
        }
    }
}

internal data class FoundLine(val id: String, val line: String)

internal fun NewContentNotice?.with(found: List<FoundLine>): NewContentNotice {
    val shown = this ?: NewContentNotice(0, emptyList(), emptyList())
    val fresh = found.distinctBy { it.id }.filterNot { it.id in shown.ids }
    return NewContentNotice(
        count = shown.count + fresh.size,
        ids = (fresh.map { it.id } + shown.ids).take(NewContentNotice.MAX_IDS),
        lines = (fresh.map { it.line } + shown.lines).take(NewContentNotice.MAX_LINES),
    )
}
