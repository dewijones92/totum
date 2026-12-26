@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.dewijones92.totum.kids.Friend
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.MOST_FRIENDS
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsShade
import kotlin.math.PI
import kotlin.math.sin

internal fun roomFor(wide: Dp): Int = (wide * MEADOW_SHARE / SMALLEST_FRIEND).toInt().coerceIn(1, MOST_FRIENDS)

@Composable
internal fun Meadow(halt: Halt, clock: FloatState, tallest: Dp, voice: KidsVoice) {
    val friends = halt.friends
    if (friends.isEmpty()) return
    val trip = halt.trip
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        val side = min(maxWidth * MEADOW_SHARE / friends.size, LARGEST_FRIEND)
        val wagons = halt.aboard.size
        Row(horizontalArrangement = Arrangement.Center) {
            friends.forEachIndexed { nth, friend ->
                key(friend.drawn) {
                    val hops = trip?.leaving?.indexOf(friend.drawn) ?: -1
                    val wagon = trip?.aboard?.indexOf(friend.drawn) ?: -1
                    val arrives = Modifier.graphicsLayer {
                        if (trip == null || trip.over) return@graphicsLayer
                        if (hops < 0) {
                            translationX = trip.travelled(trip.scene + 1) * maxWidth.toPx()
                            return@graphicsLayer
                        }
                        val late = 0.5f * hops / trip.leaving.size
                        val hopped = ((trip.hopped.value - late) * 2f).coerceIn(0f, 1f)
                        val unit = wagonIn(maxWidth.toPx(), wagons, tallest.toPx())
                        val from = wagonAt(maxWidth.toPx(), wagons, unit, wagon)
                        val to = maxWidth.toPx() / 2 + (nth - (friends.size - 1) / 2f) * side.toPx()
                        translationX = (from - to) * (1f - hopped)
                        translationY = unit * 1.34f * (1f - hopped) - sin(hopped * PI.toFloat()) * side.toPx() * 0.9f
                        val aboard = unit * 0.72f / (side.toPx() * DRAWN_SHARE)
                        scaleX = aboard + (1f - aboard) * hopped
                        scaleY = scaleX
                        alpha = if (trip.stands) 1f else 0f
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    Standing(friend, nth, side, clock, voice, arrives)
                }
            }
        }
    }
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
    val word = Words[friend.says.word].written.getValue(friend.says.language)
    val manner = remember(friend.drawn) { mannerOf(friend.drawn) }
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .size(side)
            .testTag("$KIDS_FRIEND_TAG$nth")
            .semantics { contentDescription = word }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                lively.touch()
                voice.say(listOf(friend.says))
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
    }
}

internal const val KIDS_FRIEND_TAG = "kids-friend-"
private const val MEADOW_SHARE = 0.94f
private const val DRAWN_SHARE = 0.86f
private val SMALLEST_FRIEND = 64.dp
private val LARGEST_FRIEND = 96.dp
