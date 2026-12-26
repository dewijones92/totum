@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.dewijones92.totum.kids.Calls
import com.dewijones92.totum.kids.Friend
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.MOST_FRIENDS
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsShade
import kotlin.math.PI
import kotlin.math.sin

internal fun roomFor(wide: Dp): Int = (wide * MEADOW_SHARE / SMALLEST_FRIEND).toInt().coerceIn(1, MOST_FRIENDS)

@Composable
internal fun Meadow(
    halt: Halt,
    friends: List<Friend>,
    field: Field,
    stage: Stage,
    clock: FloatState,
    voice: KidsVoice,
) {
    val trip = halt.trip ?: return
    val said = LocalWritten.current.saying.value
    val side = with(LocalDensity.current) { field.side.toDp() }
    Box(Modifier.fillMaxSize()) {
        friends.forEachIndexed { nth, friend ->
            key(friend) {
                val stands = Modifier
                    .zIndex(if (friend.says == said) 2f else if (field.inFront(nth)) 1f else 0f)
                    .graphicsLayer { stand(trip, stage, field, nth, wagon = trip.leaving.indexOf(friend)) }
                Standing(friend, nth, side, clock, voice, stands)
            }
        }
    }
}

private fun GraphicsLayerScope.stand(trip: Trip, stage: Stage, field: Field, nth: Int, wagon: Int) {
    val shot = trip.shot(stage)
    val rest = stage.atRest(trip.aboard.size).unit * TALL
    val own = field.large(nth).toward(field.small(nth, rest), trip.settled.value)
    val hopped = if (wagon < 0) 1f else trip.hop(wagon)
    val aboard = Spot(
        x = shot.wagonAt(wagon),
        foot = stage.high - shot.lift - shot.unit * 0.22f,
        side = shot.unit * 0.72f / DRAWN_SHARE,
    )
    val now = aboard.toward(own, hopped)
    transformOrigin = TransformOrigin(0.5f, 1f)
    scaleX = now.side / size.width
    scaleY = scaleX
    translationX = now.x - size.width / 2 + if (wagon < 0) trip.travelled(trip.scene + 1) * stage.wide else 0f
    translationY = now.foot - size.height - sin(hopped * PI.toFloat()) * own.side * 0.9f
    alpha = if (hopped > 0f) 1f else 0f
}

@Composable
private fun Standing(
    friend: Friend,
    nth: Int,
    side: Dp,
    clock: FloatState,
    voice: KidsVoice,
    modifier: Modifier = Modifier,
) {
    val lively = rememberLively()
    val word = Words.written(friend.says)
    val manner = remember(friend.drawn) { mannerOf(friend.drawn) }
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .size(side)
            .testTag("$KIDS_FRIEND_TAG$nth")
            .semantics { contentDescription = word }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                lively.touch()
                voice.say(listOf(friend.says), after = Calls.of(friend.says.word))
            }
            .sparkling(lively)
            .drawBehind {
                drawOval(
                    KidsShade,
                    topLeft = Offset(size.width * 0.2f, size.height * 0.92f),
                    size = Size(size.width * 0.6f, size.height * 0.09f),
                    alpha = 0.2f,
                )
            },
    ) {
        Drawn(friend.drawn, side * DRAWN_SHARE, Modifier.posed { poseOf(manner, lively.at, clock.floatValue, nth) })
        val written = LocalWritten.current
        if (written.shown && written.saying.value == friend.says) {
            val wide = side * WORD_SHARE
            NameTag(
                friend.says,
                Modifier.align(Alignment.TopCenter).offset(y = -side * WORD_RISES)
                    .requiredSize(wide, wide * written.high(friend.says.language)),
                grows = 0f,
            )
        }
    }
}

internal const val KIDS_FRIEND_TAG = "kids-friend-"
private const val WORD_SHARE = 1.4f
private const val WORD_RISES = 0.36f
private const val MEADOW_SHARE = 0.94f
private const val DRAWN_SHARE = 0.86f
internal val SMALLEST_FRIEND = 64.dp
internal val LARGEST_FRIEND = 96.dp
