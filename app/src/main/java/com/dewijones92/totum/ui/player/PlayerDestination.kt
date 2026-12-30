package com.dewijones92.totum.ui.player

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.Unavailable
import com.dewijones92.totum.data.targets.kindEmoji
import com.dewijones92.totum.ui.queue.readableOn

data class PlayerDestination(
    val id: String,
    val label: String,
    val emoji: String,
    val kind: TargetKind,
    val colour: Color,
)

internal fun Target.asDestination(colour: Color) = PlayerDestination(id, label, kindEmoji, kind, colour)

val LocalPlayerDestination = staticCompositionLocalOf<PlayerDestination?> { null }

val LocalUnavailable = staticCompositionLocalOf<Map<PlayerFeature, Unavailable>> { emptyMap() }

val LocalDestinationStrip = staticCompositionLocalOf<(@Composable (Modifier, @Composable () -> Unit) -> Unit)?> { null }

@StringRes
internal fun Unavailable.wording(): Int = when (this) {
    Unavailable.NOT_OFFERED_BY_DEVICE -> R.string.player_unavailable_not_offered
    Unavailable.PLAYS_THE_PICTURE -> R.string.player_unavailable_picture
    Unavailable.GETS_THE_ORIGINAL -> R.string.player_unavailable_original
    Unavailable.MADE_AT_HOME -> R.string.player_unavailable_made_at_home
    Unavailable.PLAYS_ONLY_THE_SOUND -> R.string.player_unavailable_only_sound
    Unavailable.CAPTIONS_ARE_NOT_SENT -> R.string.player_unavailable_captions
    Unavailable.NOT_THAT_SPEED -> R.string.player_unavailable_that_speed
    Unavailable.NOT_FOR_THIS_KIND -> R.string.player_unavailable_kind
    Unavailable.PLAYS_ONE_AFTER_THE_OTHER -> R.string.player_unavailable_gap
    Unavailable.PHONE_ONLY_SETTING -> R.string.player_unavailable_phone_setting
    Unavailable.LOADS_ON_THIS_PHONE_ONLY -> R.string.player_unavailable_phone_loaded
}

@Composable
internal fun unavailableReason(feature: PlayerFeature): String? {
    val why = LocalUnavailable.current[feature] ?: return null
    val label = LocalPlayerDestination.current?.label ?: return null
    return stringResource(why.wording(), label)
}

@Composable
internal fun PlayerDestinationTheme(destination: PlayerDestination?, content: @Composable () -> Unit) {
    if (destination == null) {
        content()
        return
    }
    val scheme = MaterialTheme.colorScheme
    val colour = destination.colour
    val container = colour.copy(alpha = CONTAINER_TINT).compositeOver(scheme.surface)
    MaterialTheme(
        colorScheme = scheme.copy(
            primary = colour,
            onPrimary = colour.readableOn(),
            primaryContainer = container,
            onPrimaryContainer = scheme.onSurface,
            secondaryContainer = container,
            onSecondaryContainer = scheme.onSurface,
        ),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

internal fun Modifier.destinationFrame(destination: PlayerDestination?): Modifier =
    if (destination == null) {
        this
    } else {
        val shape = RoundedCornerShape(FRAME_CORNER)
        padding(FRAME_MARGIN)
            .border(FRAME_BORDER, destination.colour, shape)
            .background(destination.colour.copy(alpha = FRAME_TINT), shape)
    }

internal fun Modifier.destinationWash(destination: PlayerDestination?): Modifier =
    if (destination == null) {
        this
    } else {
        background(
            Brush.verticalGradient(
                0f to destination.colour.copy(alpha = WASH_TOP),
                WASH_STOP to destination.colour.copy(alpha = WASH_BOTTOM),
            ),
        )
    }

@Composable
fun DestinationBadge(destination: PlayerDestination, modifier: Modifier = Modifier) {
    Surface(
        color = destination.colour,
        contentColor = destination.colour.readableOn(),
        shape = RoundedCornerShape(BADGE_CORNER),
        modifier = modifier.testTag(DESTINATION_BADGE_TAG),
    ) {
        Text(
            text = stringResource(R.string.player_destination_badge, destination.emoji, destination.label),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

const val DESTINATION_BADGE_TAG = "player-destination-badge"
private val BADGE_CORNER = 12.dp
private val FRAME_CORNER = 22.dp
private val FRAME_MARGIN = 6.dp
private val FRAME_BORDER = 2.dp
private const val FRAME_TINT = 0.2f
private const val CONTAINER_TINT = 0.22f
private const val WASH_TOP = 0.28f
private const val WASH_BOTTOM = 0.06f
private const val WASH_STOP = 0.6f
