@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.FirstSteps
import com.dewijones92.totum.kids.Lesson
import com.dewijones92.totum.kids.Movement
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsCloud
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMeadowPetals
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.theme.KidsStalk
import com.dewijones92.totum.theme.KidsSun
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

@Composable
internal fun FirstLesson(lesson: Lesson, travels: Travels, look: Look) = key(lesson) { Taught(lesson, travels, look) }

@Composable
private fun Taught(lesson: Lesson, travels: Travels, look: Look) {
    var steps by remember { mutableStateOf(FirstSteps(lesson)) }
    val practice = LocalPractice.current
    val word = steps.asked?.takeIf { lesson == Lesson.WORD }?.let { FirstSteps.WORDS[it].word.value }
    LaunchedEffect(Unit) { word?.let { travels.say(it) } }
    LaunchedEffect(steps.finished) {
        if (!steps.finished) return@LaunchedEffect
        delay(STANDS_MS * 3 / 2)
        travels.learnt(lesson)
    }
    fun touch(nth: Int) {
        val next = steps.touch(nth)
        if (next == steps) return
        val right = nth in next.done
        steps = next
        if (!right) practice.missed()
        travels.answers(lesson, nth, next, right)
        travels.tells(if (right) Happening.InPlace else Happening.SomethingElse)
    }
    Scenery(Place.MEADOW, Air(night = false), look.clock, Modifier.fillMaxSize())
    StopScreen(travels, look, travels.voice, word) {
        OnABoard { board ->
            when (lesson) {
                Lesson.FLOWERS -> Flowers(board, steps, look, ::touch)
                Lesson.CLOUDS -> Clouds(board, steps, ::touch)
                Lesson.COLOUR -> Drops(board, steps, ::touch)
                Lesson.WORD -> Which(board, steps, travels, look, ::touch)
            }
        }
    }
    if (steps.finished) Petals()
}

private fun Travels.answers(lesson: Lesson, nth: Int, now: FirstSteps, right: Boolean) = when (lesson) {
    Lesson.FLOWERS -> say(VISITORS[nth].second, after = Noise.CHIME)
    Lesson.CLOUDS -> sounds(Noise.PUFF)
    Lesson.COLOUR -> say("red", after = Noise.SPLASH)
    Lesson.WORD -> {
        val said = FirstSteps.WORDS[nth].word.value
        val then = now.asked?.let { FirstSteps.WORDS[it].word.value }
        val noise = if (!right) Noise.NUDGE else if (now.finished) Noise.TOOT else Noise.CHIME
        say(listOfNotNull(said, then), after = noise)
    }
}

@Composable
private fun Flowers(board: Board, steps: FirstSteps, look: Look, onTouch: (Int) -> Unit) {
    val side = board.share(0.34f)
    val spoken = stringResource(R.string.kids_lesson_flower)
    VISITORS.forEachIndexed { nth, (visitor, _) ->
        val open by animateFloatAsState(if (nth in steps.done) 1f else 0f, tween(OPENS_MS), label = "a flower opens")
        val at = flowerAt(nth)
        Box(
            Modifier
                .standing(board, side) { at }
                .testTag("$KIDS_LESSON_TAG$nth")
                .semantics { contentDescription = spoken }
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                    onTouch(nth)
                }
                .graphicsLayer {
                    transformOrigin = BOTTOM
                    rotationZ = sin(look.clock.floatValue * 1.4f + nth) * 2.5f
                }
                .drawBehind { bloom(open, KidsMeadowPetals[(nth * 2) % KidsMeadowPetals.size]) },
        ) {
            if (nth in steps.done) {
                Drawn(
                    visitor,
                    side * 0.46f,
                    Modifier.align(BiasAlignment(0f, -0.9f)).graphicsLayer {
                        scaleX = open
                        scaleY = open
                        translationY = sin(look.clock.floatValue * 2f + nth) * size.height * 0.06f
                    },
                )
            }
        }
    }
    val next = steps.asked ?: return
    val at = board.middleOf(flowerAt(next), 0.34f)
    Helping(next, board, at, at, act = null, movement = Movement.TOUCH, soon = steps.mangoDoes) { onTouch(next) }
}

private fun flowerAt(nth: Int) = Dot(0.2f + nth * 0.3f, 0.9f - 0.08f * (nth % 2))

private fun DrawScope.bloom(open: Float, petal: Color) {
    val side = size.minDimension
    val head = Offset(center.x, side * (0.42f - 0.08f * open))
    drawLine(KidsStalk, Offset(center.x, side), head, side * 0.05f, StrokeCap.Round)
    val leaf = Path().apply {
        moveTo(center.x, side * 0.86f)
        quadraticTo(center.x + side * 0.12f, side * 0.62f, center.x + side * 0.32f, side * 0.66f)
        quadraticTo(center.x + side * 0.22f, side * 0.86f, center.x, side * 0.86f)
    }
    drawPath(leaf, KidsStalk)
    repeat(PETALS) { nth ->
        val angle = nth * 2 * PI.toFloat() / PETALS
        val reach = side * (0.04f + 0.17f * open)
        drawCircle(petal, side * (0.11f + 0.035f * open), head + Offset(cos(angle), sin(angle)) * reach)
    }
    drawCircle(KidsSun, side * (0.05f + 0.07f * open), head)
}

@Composable
private fun BoxScope.Clouds(board: Board, steps: FirstSteps, onTouch: (Int) -> Unit) {
    val spoken = stringResource(R.string.kids_lesson_cloud)
    val shape = remember { cloudPath() }
    val wiped = remember { FloatArray(CLOUDS.size) }
    val done by rememberUpdatedState(steps.done)
    val touch by rememberUpdatedState(onTouch)
    val round = minOf(board.wide * 0.19f, board.high * 0.3f)
    fun wipe(at: Offset, by: Float) = CLOUDS.indices.filter { it !in done }.forEach { nth ->
        if ((board.spot(CLOUDS[nth]) - at).getDistance() > round * 1.2f) return@forEach
        wiped[nth] += by
        if (wiped[nth] > round * ENOUGH) touch(nth)
    }
    Spacer(Modifier.matchParentSize().drawBehind { rainbow(overTheSky(size), NO_COLOURS) })
    CLOUDS.forEachIndexed { nth, at ->
        val gone by animateFloatAsState(if (nth in steps.done) 1f else 0f, tween(OPENS_MS), label = "a cloud goes")
        val side = board.share(2 * round / board.side)
        Spacer(
            Modifier
                .standing(board, side) { Dot(at.x, at.y + round / board.high) }
                .testTag("$KIDS_LESSON_TAG$nth")
                .semantics {
                    contentDescription = spoken
                    role = Role.Button
                    onClick {
                        touch(nth)
                        true
                    }
                }
                .graphicsLayer {
                    alpha = 1f - gone
                    translationX = gone * size.width * if (at.x < 0.5f) -1.2f else 1.2f
                }
                .drawBehind { placed(shape, center - Offset(size.width * 0.2f, 0f), size.width * 0.5f, KidsCloud) },
        )
    }
    Box(
        Modifier.matchParentSize().testTag(KIDS_SKY_TAG).pointerInput(board) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var last = down.position
                wipe(last, round * A_TOUCH)
                drag(down.id) { finger ->
                    wipe(finger.position, (finger.position - last).getDistance())
                    last = finger.position
                }
            }
        },
    )
    val next = steps.asked ?: return
    val at = CLOUDS[next]
    Helping(
        step = next,
        board = board,
        from = Dot(at.x - 0.1f, at.y),
        to = Dot(at.x + 0.1f, at.y),
        act = null,
        movement = Movement.WIPE,
        glow = at,
        soon = steps.mangoDoes,
    ) { onTouch(next) }
}

@Composable
private fun BoxScope.Drops(board: Board, steps: FirstSteps, onTouch: (Int) -> Unit) {
    val red by animateFloatAsState(steps.done.size * A_DROP, tween(OPENS_MS), label = "the red comes back")
    val spoken = stringResource(R.string.kids_lesson_drop)
    Spacer(
        Modifier.matchParentSize().drawBehind {
            rainbow(overTheSky(size), NO_COLOURS.mapIndexed { nth, none -> if (nth == 0) red else none }, seconds = 0f)
        },
    )
    val side = maxOf(board.share(0.24f), SIGN)
    repeat(Lesson.COLOUR.things) { nth ->
        if (nth in steps.done) return@repeat
        Carried(
            board = board,
            at = dropAt(nth),
            side = side,
            spoken = spoken,
            tag = "$KIDS_LESSON_TAG$nth",
            onDrop = { there -> (there.y < 0.7f).also { if (it) onTouch(nth) } },
            onTap = { onTouch(nth) },
        ) { Spacer(Modifier.matchParentSize().drawBehind { drop(KidsRainbow.first()) }) }
    }
    val next = steps.asked ?: return
    val sky = overTheSky(Size(board.wide, board.high))
    val foot = tipOf(sky, steps.done.size * A_DROP)
    Helping(
        step = next,
        board = board,
        from = board.middleOf(dropAt(next), 0.24f),
        to = board.dot(foot + Offset(sky.width * 0.05f, 0f)),
        act = null,
        movement = Movement.DRAG,
        soon = steps.mangoDoes,
    ) { onTouch(next) }
}

private fun dropAt(nth: Int) = Dot(0.4f + 0.3f * nth, 0.98f)

private fun DrawScope.drop(colour: Color) {
    val side = size.minDimension
    val shape = Path().apply {
        moveTo(center.x, side * 0.08f)
        cubicTo(side * 0.56f, side * 0.3f, side * 0.84f, side * 0.46f, side * 0.84f, side * 0.64f)
        cubicTo(side * 0.84f, side * 1.05f, side * 0.16f, side * 1.05f, side * 0.16f, side * 0.64f)
        cubicTo(side * 0.16f, side * 0.46f, side * 0.44f, side * 0.3f, center.x, side * 0.08f)
        close()
    }
    drawPath(shape, colour)
    drawOval(KidsLight, Offset(side * 0.3f, side * 0.54f), Size(side * 0.13f, side * 0.22f), alpha = 0.7f)
}

@Composable
private fun Which(board: Board, steps: FirstSteps, travels: Travels, look: Look, onTouch: (Int) -> Unit) {
    val side = board.share(0.42f)
    FirstSteps.WORDS.forEachIndexed { nth, thing ->
        Greeting(
            drawn = thing.drawn,
            side = side,
            spoken = Words.written(travels.clip(thing.word.value)),
            tag = "$KIDS_LESSON_TAG$nth",
            clock = look.clock,
            onTouch = { onTouch(nth) },
            modifier = Modifier.standing(board, side) { whereIs(nth) },
            seed = nth,
        )
    }
    val next = steps.asked ?: return
    val at = board.middleOf(whereIs(next), 0.42f)
    Helping(next, board, at, at, act = null, movement = Movement.LISTEN, soon = steps.mangoDoes) { onTouch(next) }
}

private fun whereIs(nth: Int) = Dot(0.28f + 0.44f * nth, 0.84f)

private val VISITORS = listOf("🦋" to "butterfly", "🐝" to "bee", "🐸" to "frog")
private val CLOUDS = listOf(Dot(0.5f, 0.2f), Dot(0.22f, 0.36f), Dot(0.78f, 0.36f))
private val BOTTOM = TransformOrigin(0.5f, 1f)
internal const val KIDS_LESSON_TAG = "kids-lesson-"
internal const val KIDS_SKY_TAG = "kids-lesson-sky"
private const val PETALS = 6
private const val OPENS_MS = 700
private const val ENOUGH = 1.5f
private const val A_TOUCH = 0.55f
private const val A_DROP = 0.1f
