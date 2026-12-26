package com.dewijones92.totum.ui.common

import android.content.res.Resources
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.domain.titleOf

/** Why something asked of a row could not be done. */
sealed interface RowRefusal {
    data class NoSource(val item: MediaItem) : RowRefusal

    data class NothingToPlay(val item: MediaItem) : RowRefusal

    /** Of several added at once, [count] had nothing to play. */
    data class LeftOut(val count: Int) : RowRefusal
}

internal fun RowRefusal.words(resources: Resources): String = when (this) {
    is RowRefusal.NoSource -> resources.getString(
        when (item.pillar) {
            MediaKind.VIDEO -> R.string.row_no_channel
            MediaKind.PODCAST -> R.string.row_no_podcast
        },
        ItemShields.titleOf(item),
    )
    is RowRefusal.NothingToPlay -> resources.getString(R.string.row_nothing_to_play, ItemShields.titleOf(item))
    is RowRefusal.LeftOut -> resources.getQuantityString(R.plurals.row_left_out, count, count)
}
