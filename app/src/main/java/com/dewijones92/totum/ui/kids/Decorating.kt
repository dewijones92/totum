@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Baking
import com.dewijones92.totum.kids.Cake
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Goal
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Topping
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.theme.KidsTagEdge
import kotlin.math.roundToInt

private class CakeAt(val board: Board) {
    val side = minOf(board.wide * 0.92f, board.high * 0.76f)
    val corner = Offset((board.wide - side) / 2, 0f)

    fun dot(at: Offset): Dot = Dot((at.x - corner.x) / side, (at.y - corner.y) / side)
    fun onBoard(at: Dot): Dot = board.dot(Offset(corner.x + at.x * side, corner.y + at.y * side))
    fun onTheCake(at: Dot): Boolean = at.x in 0.1f..0.9f && at.y in 0.22f..0.87f
}

@Composable
private fun CakeAt.Standing(cake: Cake, modifier: Modifier = Modifier, candles: List<Int> = emptyList()) {
    val wide = with(LocalDensity.current) { side.toDp() }
    CakeOnAPlate(cake, Modifier.offset { IntOffset(corner.x.roundToInt(), 0) }.size(wide).then(modifier), candles)
}

@Composable
internal fun Icing(board: Board, cake: Cake, travels: Travels, onCake: (Cake) -> Unit) {
    var colour by remember { mutableStateOf(ICINGS.first()) }
    var drawn by remember { mutableStateOf(cake) }
    val at = remember(board) { CakeAt(board) }
    val keep by rememberUpdatedState(onCake)
    Box(
        Modifier.fillMaxSize().testTag(KIDS_ICING_TAG).pointerInput(at) {
            awaitEachGesture {
                val down = awaitFirstDown()
                drawn = drawn.begin(WordId(colour), at.dot(down.position))
                drag(down.id) { drawn = drawn.draw(at.dot(it.position)) }
                keep(drawn)
            }
        },
    ) { at.Standing(drawn) }
    val (from, to) = at.onBoard(Dot(0.3f, 0.6f)) to at.onBoard(Dot(0.7f, 0.62f))
    val around = Ringed(from, board.share(0.18f), stands = false)
    Helping("icing", board, from, to, Act.ICING, around, onlyAsked = drawn.lines.isNotEmpty(), help = null)
    Shelf(board, ICINGS.size) { nth, side, place ->
        val paint = ICINGS[nth]
        val spoken = Words.written(travels.clip(paint))
        Box(
            place
                .testTag("$KIDS_PAINT_TAG$paint")
                .semantics { contentDescription = spoken }
                .selectable(
                    selected = paint == colour,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.RadioButton,
                ) {
                    colour = paint
                    travels.say(paint)
                }
                .padding(side * if (paint == colour) 0f else 0.09f)
                .shadow(3.dp, CircleShape)
                .background(KidsLight, CircleShape)
                .padding(side * 0.08f)
                .background(KidsPaints[nth], CircleShape)
                .border(1.5.dp, KidsTagEdge, CircleShape),
        )
    }
}

@Composable
internal fun Fruit(board: Board, cake: Cake, travels: Travels, onCake: (Cake) -> Unit) {
    val at = remember(board) { CakeAt(board) }
    fun put(drawn: String, there: Dot): Boolean {
        if (!at.onTheCake(there)) return false
        onCake(cake.with(Topping(drawn, there)))
        FRUIT_WORDS[drawn]?.let { travels.say(it, after = Noise.POP) }
        return true
    }
    val free = PLACES[cake.toppings.size % PLACES.size]
    fun onCake(foot: Dot) = at.dot(board.spot(foot) - Offset(0f, board.side * 0.06f))
    fun overTheCake(foot: Dot): Int? = 0.takeIf { at.onTheCake(onCake(foot)) }
    at.Standing(cake, Modifier.testTag(KIDS_CAKE_TAG))
    Shelf(board, TOPPINGS.size) { nth, side, _ ->
        val drawn = TOPPINGS[nth]
        Carried(
            board = board,
            at = shelfAt(nth, TOPPINGS.size),
            side = side,
            spoken = FRUIT_WORDS[drawn]?.let { Words.written(travels.clip(it)) } ?: drawn,
            tag = "$KIDS_TOPPING_TAG$nth",
            lands = Landing(listOf(Goal(at.onBoard(free))), reach = 0f, ::overTheCake) { _, foot ->
                put(drawn, onCake(foot))
            },
            onTap = { put(drawn, free) },
        ) { Drawn(drawn, side * 0.92f) }
    }
    val first = shelfAt(0, TOPPINGS.size).let { Dot(it.x, it.y - 0.05f) }
    val top = at.onBoard(Dot(0.5f, 0.36f))
    val around = Ringed(shelfAt(0, TOPPINGS.size), shelfSide(board, TOPPINGS.size), thing = "${KIDS_TOPPING_TAG}0")
    Helping("fruit", board, first, top, Act.FRUIT, around, onlyAsked = cake.toppings.isNotEmpty(), help = null)
}

@Composable
internal fun Candles(board: Board, baking: Baking, look: Look, travels: Travels, onCandle: (Int) -> Unit) {
    val at = remember(board) { CakeAt(board) }
    val lively = rememberLively()
    val hops = Modifier.testTag(KIDS_CAKE_TAG).toy("cake", onTouch = lively::touch).sparkling(lively)
        .posed { poseOf(Manner.HOP, lively.at, look.clock.floatValue, seed = 0) }
    at.Standing(baking.cake, hops, baking.onTheCake.sorted())
    val spoken = Words.written(travels.clip("candle"))
    Shelf(board, baking.candles) { nth, side, _ ->
        if (nth in baking.onTheCake) return@Shelf
        Carried(
            board = board,
            at = shelfAt(nth, baking.candles),
            side = side,
            spoken = spoken,
            tag = "$KIDS_CANDLE_TAG$nth",
            lands = above(0.75f, Dot(0.5f, 0.2f)) { onCandle(nth) },
            onTap = { onCandle(nth) },
        ) { Spacer(Modifier.fillMaxSize().drawBehind { waitingCandle(KidsPaints[nth % 4]) }) }
    }
    val next = (0 until baking.candles).firstOrNull { it !in baking.onTheCake } ?: return
    val waits = shelfAt(next, baking.candles).let { Dot(it.x, it.y - 0.05f) }
    val side = shelfSide(board, baking.candles)
    val around = Ringed(shelfAt(next, baking.candles), side, thing = "$KIDS_CANDLE_TAG$next")
    Helping(baking.onTheCake, board, waits, Dot(0.5f, 0.2f), Act.CANDLES, around) { onCandle(next) }
}

@Composable
private fun Shelf(board: Board, many: Int, content: @Composable (Int, Dp, Modifier) -> Unit) {
    val side = shelfSide(board, many)
    Box(Modifier.fillMaxSize()) {
        repeat(many) { nth ->
            key(nth) { content(nth, side, Modifier.standing(board, side) { shelfAt(nth, many) }) }
        }
    }
}

@Composable
private fun shelfSide(board: Board, many: Int): Dp =
    min(with(LocalDensity.current) { (board.wide / many).toDp() } - 4.dp, 84.dp)

private fun shelfAt(nth: Int, of: Int) = Dot((nth + 0.5f) / of, 0.98f)

private fun DrawScope.waitingCandle(colour: Color) {
    val wide = size.width * 0.2f
    val corner = CornerRadius(wide * 0.3f)
    drawRoundRect(colour, Offset(center.x - wide / 2, size.height * 0.12f), Size(wide, size.height * 0.86f), corner)
    drawLine(KidsInk, Offset(center.x, size.height * 0.12f), Offset(center.x, 0f), wide * 0.2f)
}

private val FRUIT_WORDS = mapOf("🍓" to "strawberry", "🍇" to "grapes", "⭐" to "star")
private val PLACES = listOf(
    Dot(0.3f, 0.33f),
    Dot(0.62f, 0.32f),
    Dot(0.2f, 0.62f),
    Dot(0.78f, 0.64f),
    Dot(0.46f, 0.3f),
    Dot(0.42f, 0.66f),
    Dot(0.62f, 0.7f),
)
internal const val KIDS_ICING_TAG = "kids-icing"
internal const val KIDS_CAKE_TAG = "kids-cake"
internal const val KIDS_PAINT_TAG = "kids-paint-"
internal const val KIDS_TOPPING_TAG = "kids-topping-"
internal const val KIDS_CANDLE_TAG = "kids-candle-"
