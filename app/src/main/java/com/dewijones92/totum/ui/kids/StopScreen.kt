@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.theme.KidsPaints

@Composable
internal fun VoyageScreen(
    travels: Travels,
    visit: Visit,
    look: Look,
    night: Boolean,
) = CompositionLocalProvider(LocalRideWeather provides weatherOf(travels.voyage.ride)) {
    val stop = travels.stop
    val ride = travels.ride
    val lesson = travels.lesson
    when (val beside = travels.aside) {
        Aside.Dressing -> DressingRoom(travels, look)
        Aside.Album -> AlbumBook(travels, look)
        is Aside.Story -> StoryScene(beside, travels, look)
        null -> when {
            ride != null -> RideScreen(ride, travels, look, night)
            stop != null && stop.look.mangoPlaysAPart -> MangoIsElsewhere { stop.look.Playing(travels, look) }
            stop != null -> stop.look.Playing(travels, look)
            lesson != null -> FirstLesson(lesson, travels, look)
            else -> VoyageMap(travels, visit, look, night)
        }
    }
}

@Composable
private fun MangoIsElsewhere(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalMangoIsElsewhere provides true, content = content)

@Composable
internal fun StopScreen(
    travels: Travels,
    look: Look,
    voice: KidsVoice,
    asked: String?,
    onDone: (() -> Unit)? = null,
    clearOf: Dp = 0.dp,
    asks: (() -> Unit)? = asked?.let { { travels.say(it) } },
    board: @Composable BoxScope.() -> Unit,
) = Box(Modifier.fillMaxSize().safeDrawingPadding()) {
    AsksAgain(asks)
    Framed(
        look = look,
        sign = Sign(travels.language, travels.others, travels::turn),
        asked = asked?.let(travels::clip),
        voice = voice,
        onHome = travels::toTheMap,
        modifier = Modifier.fillMaxSize(),
        below = look.room.teller + EDGE,
        board = board,
    )
    if (onDone != null) {
        val above = if (look.room.wide || asked == null) 0.dp else look.room.teller + EDGE + clearOf
        val place = Modifier.align(Alignment.BottomEnd).padding(EDGE).padding(bottom = above)
        OnWithTheTrain(look.clock, onDone, place)
    }
}

@Composable
private fun OnWithTheTrain(clock: FloatState, onDone: () -> Unit, modifier: Modifier) {
    val spoken = stringResource(R.string.kids_go_on)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(TRAIN_BUTTON)
            .testTag(KIDS_GO_ON_TAG)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onDone)
            .posed { poseOf(Manner.HOP, 1f, clock.floatValue * 2f, seed = 0) }
            .shadow(4.dp, CircleShape)
            .background(KidsPaints[2], CircleShape),
    ) { Drawn("🚂", TRAIN_BUTTON * 0.7f, Modifier.graphicsLayer { scaleX = -1f }) }
}

internal const val KIDS_GO_ON_TAG = "kids-go-on"
private val TRAIN_BUTTON = 84.dp
