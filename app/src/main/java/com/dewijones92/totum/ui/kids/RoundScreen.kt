@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import kotlinx.coroutines.delay

@Composable
internal fun RoundScreen(round: Round, visit: Visit, look: Look, voice: KidsVoice, onFull: () -> Unit) {
    val full by rememberUpdatedState(onFull)
    val here = remember { Animatable(1f) }
    LaunchedEffect(round.finished) {
        if (round.finished) {
            delay(STANDS_MS)
            here.animateTo(0f, tween(FADES_MS))
            full()
        }
    }
    val fades = Modifier.graphicsLayer {
        alpha = here.value
        translationY = (here.value - 1f) * size.height * RISES
    }
    Column(Modifier.fillMaxSize()) {
        RoundAt(round, visit, look, voice, Modifier.weight(1f).then(fades))
        Train(
            wagons = round.wagons,
            aboard = round.aboard,
            land = look.land,
            clock = look.clock,
            tallest = look.room.train,
        )
    }
}

@Composable
private fun RoundAt(round: Round, visit: Visit, look: Look, voice: KidsVoice, modifier: Modifier) = Column(modifier) {
    val asked = round.question
    if (look.room.wide) {
        val sides = if (look.room.large) LARGE_SIDES else if (look.room.flags) FLAG_SIDES else SIDES
        Row(Modifier.weight(1f).padding(horizontal = EDGE).padding(top = EDGE)) {
            Column(Modifier.width(sides.first).fillMaxHeight(), Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LanguageSign(round, visit, look.room)
                    if (look.room.flags) OtherFlags(round, visit)
                }
                if (asked != null) Teller(asked, voice, look)
            }
            Box(Modifier.weight(1f)) { ChangingBoard(round, look.clock, visit::tap) }
            Box(Modifier.width(sides.second), contentAlignment = Alignment.TopEnd) { HomeButton(visit::leave) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = EDGE)) {
            Spacer(Modifier.size(CORNER))
            Row(
                horizontalArrangement = Arrangement.spacedBy(EDGE, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                LanguageSign(round, visit, look.room)
                if (look.room.flags) OtherFlags(round, visit)
            }
            HomeButton(visit::leave)
        }
        Box(Modifier.weight(1f).padding(horizontal = EDGE)) { ChangingBoard(round, look.clock, visit::tap) }
        if (asked != null) Teller(asked, voice, look, Modifier.padding(start = EDGE, top = EDGE))
    }
}

@Composable
private fun LanguageSign(round: Round, visit: Visit, room: Room) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    itemVerticalAlignment = Alignment.CenterVertically,
    modifier = Modifier
        .testTag(KIDS_LANGUAGE_TAG)
        .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            enabled = visit.others(round).isNotEmpty(),
            onClickLabel = stringResource(R.string.kids_next_language),
            role = Role.Button,
            onClick = { visit.turn() },
        )
        .background(KIDS_PAPER, RoundedCornerShape(20.dp))
        .padding(horizontal = 12.dp, vertical = 8.dp),
) {
    Box {
        WavingFlag(round.language, room.flag)
        if (!room.flags && visit.others(round).isNotEmpty()) {
            Turning(Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 6.dp))
        }
    }
    val names = listOf(round.language.ownName, round.language.englishName).distinct().take(if (room.low) 1 else 2)
    Column {
        names.forEachIndexed { nth, name ->
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium.copy(localeList = round.language.letters),
                fontWeight = if (nth == 0) FontWeight.Bold else FontWeight.Normal,
                color = KidsInk,
            )
        }
    }
}

@Composable
private fun OtherFlags(round: Round, visit: Visit) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    visit.others(round).forEach { language ->
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(OTHER_FLAG * FLAG_SHAPE + 12.dp, OTHER_FLAG + 12.dp)
                .testTag("$KIDS_FLAG_TAG${language.code}")
                .semantics { contentDescription = language.ownName }
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                    visit.turn(language)
                }
                .background(KIDS_PAPER, RoundedCornerShape(16.dp)),
        ) { Flag(language, OTHER_FLAG) }
    }
}

@Composable
private fun Turning(modifier: Modifier) = Spacer(
    modifier.size(26.dp).background(KidsLight, CircleShape).drawBehind { turningArrow() },
)

private fun DrawScope.turningArrow() {
    val side = size.minDimension
    val way = Rect(center, side * 0.26f)
    drawArc(KidsInk, 30f, 285f, useCenter = false, way.topLeft, way.size, style = Stroke(side * 0.11f))
    val tip = Path().apply {
        moveTo(center.x + side * 0.06f, center.y - side * 0.2f)
        lineTo(center.x + side * 0.38f, center.y - side * 0.24f)
        lineTo(center.x + side * 0.26f, center.y + side * 0.06f)
        close()
    }
    drawPath(tip, KidsInk)
}

@Composable
private fun HomeButton(onOver: () -> Unit) {
    val home = stringResource(R.string.kids_home)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(CORNER)
            .testTag(KIDS_HOME_TAG)
            .semantics { contentDescription = home }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onOver)
            .padding(6.dp)
            .shadow(4.dp, CircleShape)
            .background(KidsLight, CircleShape),
    ) { Drawn("🏠", 40.dp) }
}

@Composable
private fun ChangingBoard(round: Round, clock: FloatState, onTap: (Int) -> Unit) = AnimatedContent(
    targetState = round,
    contentKey = Round::page,
    transitionSpec = {
        val comes = tween<Float>(COMES_MS, delayMillis = CHEERS_MS)
        (fadeIn(comes) + scaleIn(comes, initialScale = 0.8f)).togetherWith(fadeOut(tween(COMES_MS, CHEERS_MS)))
    },
    label = "the next question",
) { shown ->
    CompositionLocalProvider(LocalAsked provides round.question) {
        shown.game.look.Board(shown, clock) { spot -> if (!transition.isRunning) onTap(spot) }
    }
}

internal const val KIDS_LANGUAGE_TAG = "kids-language"
internal const val KIDS_HOME_TAG = "kids-home"
internal const val STANDS_MS = 1_000L
internal const val FADES_MS = 400
private val SIDES = 148.dp to 148.dp
private val FLAG_SIDES = 184.dp to 88.dp
private val LARGE_SIDES = 236.dp to 88.dp
private val OTHER_FLAG = 54.dp
private const val CHEERS_MS = 800
private const val RISES = 0.08f
private const val COMES_MS = 250
