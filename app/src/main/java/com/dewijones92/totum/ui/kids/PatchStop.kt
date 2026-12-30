@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Find
import com.dewijones92.totum.kids.Goal
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Loading
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.PumpkinField
import com.dewijones92.totum.kids.PumpkinSize
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsWagons
import com.dewijones92.totum.theme.KidsWheel
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun PatchStop(travels: Travels, look: Look, voice: KidsVoice) {
    var field by remember { mutableStateOf(PumpkinField.of(travels.voyage.patchesPlayed)) }
    var loading by remember { mutableStateOf(Loading()) }
    val practice = LocalPractice.current
    val asked = field.asked?.what?.word ?: loading.asked?.spoken
    LaunchedEffect(Unit) { asked?.let { travels.say(it) } }
    LaunchedEffect(loading.done) { if (loading.done) practice.done(Act.LOAD) }
    val wayOn = rememberWayOn(
        travels = travels,
        done = loading.done,
        luggage = { travels.voyage.luggage.copy(friends = field.aboard - PumpkinField.PUMPKIN) },
    )
    GroundAt(Place.MEADOW, look)
    StopScreen(travels, look, voice, asked, onDone = wayOn) {
        OnABoard { board ->
            Farm(board)
            if (field.done) {
                Wagons(board, loading, look, travels) { size, wagon ->
                    val next = loading.put(size, wagon)
                    val fits = next != loading
                    loading = next
                    travels.say(listOfNotNull(size.spoken, next.asked?.spoken), after = Noise.POP)
                    travels.tells(if (fits) Happening.InPlace else Happening.SomethingElse)
                    fits
                }
            } else {
                val spoken = Words.written(travels.clip(checkNotNull(field.asked).what.word))
                Tractor(board, field, look.clock, spoken) { at ->
                    val next = field.drive(at)
                    val met = next.aboard - field.aboard.toSet()
                    if (next.done && !field.done) practice.done(Act.DRIVE)
                    field = next
                    if (met.isNotEmpty()) {
                        val then = next.asked?.what?.word ?: Loading().asked?.spoken
                        travels.say(met.map(Passenger::word) + listOfNotNull(then))
                        travels.tells(Happening.InPlace)
                    }
                }
            }
        }
    }
}

@Composable
private fun Farm(board: Board) {
    val hill = Dot(if (board.wide > board.high) 0.6f else 0.52f, 0.5f)
    Drawn("castle", board.share(0.2f), Modifier.standing(board, board.share(0.2f)) { hill })
    Drawn("barn", board.share(0.4f), Modifier.standing(board, board.share(0.4f)) { Dot(0.16f, 0.6f) })
}

@Composable
private fun Tractor(board: Board, field: PumpkinField, clock: FloatState, spoken: String, onMove: (Dot) -> Unit) {
    val at = remember { Animatable(board.spot(field.tractor), Offset.VectorConverter) }
    var right by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val move by rememberUpdatedState(onMove)
    fun drive(to: Offset) {
        if (abs(to.x - at.value.x) > board.side * 0.02f) right = to.x > at.value.x
        scope.launch { at.animateTo(to, ROLLS) { move(board.dot(value)) } }
    }
    val onward by rememberUpdatedState { field.asked?.let { drive(board.spot(it.at)) } }
    Box(
        Modifier.fillMaxSize().testTag(KIDS_FIELD_TAG).spokenButton(spoken) { onward() }.pointerInput(board) {
            awaitEachGesture {
                val down = awaitFirstDown()
                drive(down.position)
                drag(down.id) { drive(it.position) }
            }
        },
    ) {
        field.waiting.forEachIndexed { nth, find -> key(find.what) { Waiting(find, nth, board, clock) } }
        val side = board.share(0.3f)
        val way = if (right) 1f else -1f
        val hitch = Offset(way * board.side * 0.27f, 0f)
        Hitched(field.aboard, side, Modifier.standing(board, side) { board.dot(at.value - hitch) }, way)
        val turned = Modifier.standing(board, side) { board.dot(at.value) }.testTag(KIDS_HERO_TAG)
        Box(turned) {
            Drawn("🚜", side, Modifier.graphicsLayer { scaleX = -way })
            DriverInWindow(
                side = side * 0.36f,
                tag = KIDS_TRACTOR_DRIVER_TAG,
                modifier = Modifier.align(BiasAlignment(-way * 0.28f, -0.42f)),
            )
        }
        field.asked?.let { asked ->
            val tractor = board.dot(at.targetValue)
            Helping(
                step = field.aboard.size,
                board = board,
                from = tractor,
                to = asked.at,
                act = Act.DRIVE,
                around = Ringed(tractor, side),
            ) { onward() }
        }
    }
}

@Composable
private fun Waiting(find: Find, nth: Int, board: Board, clock: FloatState) {
    val side = board.share(if (find.what == PumpkinField.PUMPKIN) 0.3f else 0.22f)
    val manner = remember(find) { mannerOf(find.what.drawn) }
    Drawn(
        find.what.drawn,
        side,
        Modifier.standing(board, side) { find.at }.posed { poseOf(manner, 1f, clock.floatValue * 2f, nth) },
    )
}

@Composable
private fun Hitched(aboard: List<Passenger>, side: Dp, modifier: Modifier, way: Float) = Box(modifier) {
    aboard.forEachIndexed { nth, friend ->
        Drawn(
            friend.drawn,
            side * 0.42f,
            Modifier.align(BiasAlignment(-0.75f + nth * 0.7f, -0.35f)),
        )
    }
    Drawn("trailer", side, Modifier.graphicsLayer { scaleX = way })
}

@Composable
private fun Wagons(
    board: Board,
    loading: Loading,
    look: Look,
    travels: Travels,
    onPut: (PumpkinSize, PumpkinSize) -> Boolean,
) {
    val roll = remember { Animatable(1f) }
    LaunchedEffect(Unit) { roll.animateTo(0f, tween(ROLLS_IN_MS, easing = FastOutSlowInEasing)) }
    PumpkinSize.entries.forEach { size ->
        val side = board.share(size.share * 1.35f)
        Box(Modifier.standing(board, side) { Dot(size.across + roll.value, 0.98f) }) {
            if (size in loading.placed) {
                StaysToPlayWith(loading.done, travels) {
                    val place = Modifier.align(BiasAlignment(0f, -0.35f))
                    Hopping("pumpkin", side * 0.62f, now = false, look, place, word = size.spoken)
                }
            }
            Spacer(Modifier.fillMaxSize().drawBehind { openWagon(KidsWagons[size.ordinal]) })
        }
    }
    val wagons = PumpkinSize.entries.map { Goal(Dot(it.across, 0.88f), open = it !in loading.placed) }
    PumpkinSize.entries.filter { it !in loading.placed }.forEach { size ->
        key(size) {
            val side = board.share(size.share)
            Carried(
                board = board,
                at = size.waits,
                side = maxOf(side, 64.dp),
                spoken = Words.written(travels.clip(size.spoken)),
                tag = "$KIDS_PUMPKIN_TAG${size.name}",
                lands = Landing(wagons, 0.2f, ::wagonUnder) { wagon, _ -> onPut(size, PumpkinSize.entries[wagon]) },
                onTap = { onPut(size, size) },
            ) { Drawn("pumpkin", side) }
        }
    }
    loading.asked?.let { size ->
        val middle = board.middleOf(size.waits, size.share)
        val side = maxOf(board.share(size.share), 64.dp)
        val around = Ringed(size.waits, side, thing = "$KIDS_PUMPKIN_TAG${size.name}")
        Helping(loading.placed.size, board, middle, Dot(size.across, 0.88f), Act.LOAD, around) { onPut(size, size) }
    }
}

private fun wagonUnder(foot: Dot): Int? =
    PumpkinSize.entries.firstOrNull { foot.y > 0.76f && abs(it.across - foot.x) < 0.14f }?.ordinal

private fun DrawScope.openWagon(colours: List<Color>) {
    val brush = Brush.verticalGradient(colours, startY = size.height * 0.5f, endY = size.height * 0.85f)
    drawRoundRect(
        brush,
        Offset(size.width * 0.04f, size.height * 0.5f),
        Size(size.width * 0.92f, size.height * 0.36f),
        CornerRadius(size.width * 0.08f),
    )
    listOf(0.25f, 0.75f).forEach { x ->
        val middle = Offset(size.width * x, size.height * 0.88f)
        drawCircle(KidsWheel, size.width * 0.11f, middle)
        drawCircle(KidsLight, size.width * 0.05f, middle)
    }
}

private val PumpkinSize.spoken: String
    get() = when (this) {
        PumpkinSize.SMALL -> "small-pumpkin"
        PumpkinSize.MIDDLE -> "pumpkin"
        PumpkinSize.BIG -> "big-pumpkin"
    }

private val PumpkinSize.share: Float get() = 0.15f + ordinal * 0.08f
private val PumpkinSize.across: Float get() = listOf(0.11f, 0.385f, 0.77f)[ordinal]
private val PumpkinSize.waits: Dot get() = listOf(Dot(0.72f, 0.68f), Dot(0.18f, 0.7f), Dot(0.45f, 0.72f))[ordinal]

private val ROLLS = spring<Offset>(Spring.DampingRatioNoBouncy, Spring.StiffnessVeryLow)
internal const val KIDS_FIELD_TAG = "kids-field"
internal const val KIDS_PUMPKIN_TAG = "kids-pumpkin-"
private const val ROLLS_IN_MS = 1_200
