package com.dewijones92.totum.data.targets

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One stretch of a device's new list: rows the phone already holds, or rows it does not. */
@Serializable
public sealed interface QueuePart {

    @Serializable
    @SerialName("keep")
    public data class Keep(val from: Int, val count: Int) : QueuePart

    @Serializable
    @SerialName("rows")
    public data class Rows(val rows: List<TargetEntry>) : QueuePart
}

/** How to make a device's list out of the one with the revision [since], and what the result must come to. */
@Serializable
public data class QueueChange(
    val since: Long,
    val parts: List<QueuePart>,
    val count: Int,
    val check: Long,
) {
    val rowsSent: Int get() = parts.sumOf { if (it is QueuePart.Rows) it.rows.size else 0 }

    /** Null when these parts do not make the list the Pi has. */
    public fun appliedTo(held: List<TargetEntry>): List<TargetEntry>? {
        val made = ArrayList<TargetEntry>()
        parts.forEach { part ->
            when (part) {
                is QueuePart.Rows -> made += part.rows
                is QueuePart.Keep -> {
                    if (part.from < 0 || part.count < 0 || part.count > held.size - part.from) return null
                    made += held.subList(part.from, part.from + part.count)
                }
            }
        }
        return made.takeIf { it.size == count && checkOf(it) == check }
    }

    public companion object {
        private const val ROW_STEP = 1_000_003L

        /** Whole rows are compared, so a row whose title or length changed is sent again. Null when none stayed. */
        public fun between(since: Long, old: List<TargetEntry>, new: List<TargetEntry>): QueueChange? {
            val placeOf = HashMap<String, Int>(old.size * 2)
            old.forEachIndexed { index, row -> placeOf.putIfAbsent(row.item.itemId, index) }
            val parts = ArrayList<QueuePart>()
            var from = 0
            var kept = 0
            val fresh = ArrayList<TargetEntry>()
            fun closeKept() {
                if (kept > 0) parts += QueuePart.Keep(from, kept)
                kept = 0
            }
            fun closeFresh() {
                if (fresh.isNotEmpty()) parts += QueuePart.Rows(fresh.toList())
                fresh.clear()
            }
            new.forEach { row ->
                val place = placeOf[row.item.itemId]?.takeIf { old[it] == row }
                if (place == null) {
                    closeKept()
                    fresh += row
                } else {
                    closeFresh()
                    if (kept == 0 || place != from + kept) {
                        closeKept()
                        from = place
                    }
                    kept++
                }
            }
            closeKept()
            closeFresh()
            if (parts.none { it is QueuePart.Keep }) return null
            return QueueChange(since, parts, new.size, checkOf(new))
        }

        public fun checkOf(rows: List<TargetEntry>): Long = rows.fold(1L) { sum, row -> sum * ROW_STEP + markOf(row) }

        /**
         * Every field is named here, in this order, because a phone and a Pi of different versions must get the same
         * number. A field added to a row later stays out, or the two would never agree until both are updated.
         */
        private fun markOf(row: TargetEntry): Int = with(row.item) {
            listOf(
                itemId,
                sourceId,
                title,
                author,
                thumbnailUrl,
                mediaUrl,
                contentKind,
                playbackType,
                handle,
                durationMs,
                sourceUrl,
                membersOnly,
                publisher,
                albumId,
                albumTitle,
                publishedAtMs,
                publishedText,
                viewsText,
                row.groupId,
                row.groupTitle,
                row.addedBy,
                row.reportsToYouTube,
                row.loop,
                row.addedAtMs,
            ).hashCode()
        }
    }
}
