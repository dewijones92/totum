@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.theme.KidsLight
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

@Composable
internal fun StoryScene(story: Aside.Story, travels: Travels, look: Look) {
    val opens = story is Aside.Opens
    val tells = story.chapter.look.scenes.let { if (opens) it.opens else it.closes }
    val title = stringResource(story.chapter.look.title)
    val spoken = stringResource(if (opens) R.string.kids_scene_opens else R.string.kids_scene_closes, title)
    var at by remember(story) { mutableIntStateOf(0) }
    val lively = rememberLively()
    val over by rememberUpdatedState { travels.told(story) }
    LaunchedEffect(story) {
        tells.forEachIndexed { nth, thing ->
            at = nth
            lively.touch()
            travels.say(thing.word.value, after = Noise.CHIME.takeIf { nth == 0 })
            travels.settles(EACH_MS)
        }
        delay(if (opens) STANDS_MS else STANDS_MS * 4)
        over()
    }
    Box(
        Modifier
            .fillMaxSize()
            .testTag(KIDS_SCENE_TAG)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { over() },
    ) {
        story.chapter.look.land.let { GroundAt(it.place, look, it.night) }
        ColourComes(story, travels.voyage, look)
        OnABoard(Modifier.safeDrawingPadding()) { board ->
            if (opens) Thinks(board, tells[at], look, lively) else Friends(board, story.chapter, travels, look)
            TellingMango(board, look)
        }
        if (!opens) Petals()
    }
}

@Composable
private fun ColourComes(story: Aside.Story, voyage: Voyage, look: Look) {
    val was = (story as? Aside.Closes)?.was
    val again = was == 1f
    val nth = story.chapter.ordinal
    val before = 1f - 1f / story.chapter.stops.size
    val now = voyage.coloured(story.chapter)
    val star = remember { starPath() }
    val comes = remember { Animatable(0f) }
    LaunchedEffect(Unit) { if (was != null) comes.animateTo(1f, tween(COMES_MS, delayMillis = 500)) }
    Spacer(
        Modifier.fillMaxSize().safeDrawingPadding().drawBehind {
            val sky = overTheSky(size)
            val colours = voyage.rainbow
            val share = if (was == null) now else was + (now - was) * comes.value
            rainbow(sky, colours.having(nth, share), look.clock.floatValue)
            val stars = if (again && story.chapter == Chapter.FESTIVAL) ALL_THE_STARS else voyage.starred
            val lit = before + (1f - before) * comes.value
            starsOn(sky, if (was != null && voyage.ride > 0) stars.having(nth, lit) else stars, star)
            if (again && nth < Voyage.COLOURS) glint(sky, nth, comes.value)
        },
    )
}

private fun List<Float>.having(nth: Int, now: Float) = mapIndexed { at, share -> if (at == nth) now else share }

@Composable
private fun TellingMango(board: Board, look: Look) {
    val mascot = LocalMango.current ?: return
    val side = board.share(0.5f)
    Box(Modifier.standing(board, side) { Dot(if (board.wide > board.high) 0.24f else 0.3f, 0.98f) }) {
        MangoHere(mascot, look.clock, Modifier.height(side).align(Alignment.BottomCenter))
    }
}

@Composable
private fun BoxScope.Thinks(board: Board, thing: Passenger.Ours, look: Look, lively: Lively) {
    val side = board.share(0.46f)
    val foot = if (board.wide > board.high) Dot(0.62f, 0.86f) else Dot(0.66f, 0.72f)
    Spacer(Modifier.matchParentSize().drawBehind { thought(board, foot, board.side * 0.46f) })
    Box(Modifier.standing(board, side) { foot }, Alignment.Center) {
        key(thing) {
            Drawn(
                thing.drawn,
                side * 0.6f,
                Modifier.posed { poseOf(Manner.POP, lively.at, look.clock.floatValue, seed = 0) },
            )
        }
    }
}

private fun DrawScope.thought(board: Board, foot: Dot, side: Float) {
    val middle = board.spot(foot) - Offset(0f, side / 2)
    listOf(-0.34f to 0.06f, 0.34f to 0.06f, -0.16f to -0.16f, 0.18f to -0.16f, 0f to 0.14f).forEach { (x, y) ->
        drawCircle(KidsLight, side * 0.34f, middle + Offset(x * side, y * side))
    }
    drawOval(KidsLight, middle - Offset(side * 0.55f, side * 0.35f), Size(side * 1.1f, side * 0.7f))
    val mouth = Offset(board.wide * 0.36f, board.high * 0.76f)
    val edge = middle + Offset(-side * 0.6f, side * 0.4f)
    listOf(0.25f to 0.035f, 0.55f to 0.05f, 0.85f to 0.065f).forEach { (along, round) ->
        drawCircle(KidsLight, side * round, mouth + (edge - mouth) * along)
    }
}

@Composable
private fun Friends(board: Board, chapter: Chapter, travels: Travels, look: Look) {
    val aside = board.wide > board.high
    val scenes = chapter.look.scenes
    val cake = travels.voyage.lastCake.takeIf { chapter in CAKES }
    val side = board.share(0.34f)
    val middle = if (aside) 0.56f else 0.7f
    val made = Modifier.standing(board, side) { Dot(middle, 0.97f) }
    if (cake != null) CakeOnAPlate(cake, made) else Drawn(scenes.made, side, made)
    scenes.guests.forEachIndexed { nth, drawn ->
        val at = if (aside) Dot(0.74f + 0.15f * nth, 0.96f) else Dot(0.56f + 0.28f * nth, 0.72f)
        val small = board.share(0.24f)
        Drawn(
            drawn,
            small,
            Modifier.standing(board, small) { at }.graphicsLayer {
                translationY = -size.height * 0.12f * abs(sin(look.clock.floatValue * 3f + nth))
            },
        )
    }
}

internal const val KIDS_SCENE_TAG = "kids-scene"
private val ALL_THE_STARS = List(Voyage.COLOURS) { 1f }
private val CAKES = setOf(Chapter.BIRTHDAY, Chapter.FESTIVAL)
private const val EACH_MS = 1_300L
private const val COMES_MS = 2_200
