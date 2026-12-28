@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsShade

@Composable
internal fun GameChooser(visit: Visit, night: Boolean, clock: FloatState) =
    Grid(visit.games.size, tallest = 1.35f) { spot, size -> World(visit.games[spot], visit, spot, size, night, clock) }

@Composable
private fun World(
    game: Game,
    visit: Visit,
    spot: Int,
    size: DpSize,
    night: Boolean,
    clock: FloatState,
) {
    val title = stringResource(game.look.title)
    val side = minOf(size.width, size.height)
    val shape = RoundedCornerShape(side * 0.2f)
    val lively = rememberLively()
    Box(
        Modifier
            .size(size)
            .testTag("$KIDS_CARD_TAG$spot")
            .semantics { contentDescription = title }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                visit.play(game)
            }
            .shadow(side * 0.06f, shape, ambientColor = KidsShade, spotColor = KidsShade)
            .clip(shape),
    ) {
        val look = game.look
        Scenery(look.place, Air(night || look.atNight), clock)
        with(look) { Tile(side, Poses(clock, lively), landOf(place, Air(night))) }
        Garland(game, visit.pennants(game), newest = visit.pennant == game, side)
        Spacer(Modifier.matchParentSize().border(side * 0.03f, KidsLight, shape))
    }
}
