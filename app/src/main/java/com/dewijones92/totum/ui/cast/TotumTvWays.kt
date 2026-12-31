package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.NearbyRow
import com.dewijones92.totum.playback.cast.tv.PlaysFrom
import com.dewijones92.totum.ui.queue.PlayOnHintLine

/** What a tap on the row does, in words, for a TV that the home server reaches too. */
@Composable
internal fun TvWayHint(row: NearbyRow) {
    val home = row.fromHome ?: return
    val words = when {
        !row.isFound -> R.string.tv_way_only_home
        row.onTap == PlaysFrom.HOME -> R.string.tv_way_tap_home
        row.onTap == PlaysFrom.THIS_PHONE -> R.string.tv_way_tap_phone
        else -> R.string.tv_way_choose
    }
    Text(
        stringResource(words),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag(TV_WAY_HINT_PREFIX + home.id),
    )
    PlayOnHintLine(home)
}

/** Both ways to a TV, or the button that opens the second one. */
@Composable
internal fun TvWayButtons(row: NearbyRow, pick: NearbyPick, modifier: Modifier = Modifier) {
    val offers = pick.canLetIn(row)
    if (row.fromHome == null && !offers) return
    FlowRow(
        modifier = modifier.widthIn(max = MOST_WIDE),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (offers) {
            WayButton(R.string.let_tv_in_yes, LET_TV_IN_PREFIX + row.device.id) { pick.letIn(row) }
        }
        if (row.hasBothWays) {
            WayButton(R.string.tv_way_phone, TV_WAY_PHONE_PREFIX + row.device.id) {
                pick.take(row, PlaysFrom.THIS_PHONE)
            }
        }
        if (row.fromHome != null) {
            WayButton(R.string.tv_way_home, TV_WAY_HOME_PREFIX + row.device.id) { pick.take(row, PlaysFrom.HOME) }
        }
    }
}

@Composable
private fun WayButton(words: Int, tag: String, onClick: () -> Unit) =
    FilledTonalButton(onClick = onClick, modifier = Modifier.testTag(tag)) { Text(stringResource(words)) }

const val TV_WAY_HINT_PREFIX: String = "tv-way-hint-"
const val TV_WAY_PHONE_PREFIX: String = "tv-way-phone-"
const val TV_WAY_HOME_PREFIX: String = "tv-way-home-"
const val LET_TV_IN_PREFIX: String = "let-tv-in-"
private val MOST_WIDE = 280.dp
