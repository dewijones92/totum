@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Goal
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Order
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Serving
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsStarDim
import kotlin.math.roundToInt

internal class OfferLook(val act: Act, val tag: String, val word: (Int) -> String, val reach: Float = 0.42f)

internal class Asks(val step: Any, val offer: Int?, val to: Dot, val fits: (Int) -> Boolean)

@Composable
internal fun Offering(
    board: Board,
    bench: Bench,
    many: Int,
    asks: Asks,
    look: OfferLook,
    travels: Travels,
    onGive: (Int) -> Boolean,
    piece: @Composable BoxScope.(Int, Dp) -> Unit,
) {
    val practice = LocalPractice.current
    fun give(nth: Int): Boolean = onGive(nth).also { taken ->
        travels.tells(if (taken) Happening.InPlace else Happening.SomethingElse)
    }
    val side = maxOf(board.share(bench.share), 64.dp)
    repeat(many) { nth ->
        key(nth) {
            Carried(
                board = board,
                at = bench.waits(nth),
                side = side,
                spoken = Words.written(travels.clip(look.word(nth))),
                tag = "${look.tag}$nth",
                lands = Landing(listOf(Goal(asks.to)), look.reach, fits = { asks.fits(nth) }) { _, _ -> give(nth) },
                onTap = { if (!give(nth)) practice.missed() },
            ) { piece(nth, side) }
        }
    }
    val offer = asks.offer ?: return
    val from = board.middleOf(bench.waits(offer), bench.share)
    val around = Ringed(bench.waits(offer), side, thing = "${look.tag}$offer")
    Helping(asks.step, board, from, asks.to, look.act, around) { give(offer) }
}

internal class ServeLook(
    val act: Act,
    val tag: String,
    val goods: List<Passenger.Ours>,
    val guests: List<String>,
    val noise: Noise,
    val looksLeft: Boolean = false,
) {
    fun word(order: Order): String = goods[order.kind ?: 0].word.value

    fun asks(order: Order): List<String> = listOf(numbered(order.count), word(order))
}

private fun Modifier.turned(look: ServeLook, bench: Bench): Modifier =
    if (look.looksLeft && bench.aside) graphicsLayer { scaleX = -1f } else this

internal fun numbered(count: Int): String = Words.numbers[count - 1].id.value

@Composable
internal fun Serves(
    board: Board,
    serving: Serving,
    look: ServeLook,
    travels: Travels,
    scene: Look,
    onGiven: (Serving) -> Unit,
) {
    val practice = LocalPractice.current
    val many = if (look.goods.size == 1) 3 else look.goods.size
    val bench = remember(board) { Bench(board, many) }
    val room = remember(board) { ServedIn(board, bench.room) }
    fun give(nth: Int): Boolean {
        val asked = serving.asked ?: return true.also { travels.sounds(look.noise) }
        val next = serving.give(nth % look.goods.size)
        if (next == serving) {
            travels.say(look.word(asked), after = Noise.NUDGE)
            return false
        }
        val then = next.asked?.takeIf { next.nth > serving.nth }?.let(look::asks).orEmpty()
        travels.say(listOf(numbered(serving.given + 1)) + then, after = look.noise)
        if (next.done) practice.done(look.act)
        onGiven(next)
        return true
    }
    repeat(minOf(serving.nth, serving.orders.lastIndex)) { nth ->
        val side = board.share(room.share * 0.5f)
        val place = Modifier.standing(board, side) { room.served(nth) }.turned(look, bench)
        key(nth) { Hopping(look.guests[nth], side, now = true, scene, place, noise = look.noise) }
    }
    val here = minOf(serving.nth, serving.orders.lastIndex)
    val side = board.share(room.share)
    key(here) {
        val place = Modifier.standing(board, side) { room.guest }.turned(look, bench)
        Hopping(look.guests[here], side, now = true, scene, place, noise = look.noise)
        Wants(room.bubble, look, serving.orders[here], given = if (serving.done) Int.MAX_VALUE else serving.given)
    }
    val offer = serving.asked?.let { it.kind ?: 0 }
    val asks = Asks(serving.nth to serving.given, offer, room.mouth(board)) { serving.fits(it % look.goods.size) }
    val offered = OfferLook(look.act, look.tag, { look.goods[it % look.goods.size].word.value })
    Offering(board, bench, many, asks, offered, travels, ::give) { nth, high ->
        Drawn(look.goods[nth % look.goods.size].drawn, high)
    }
}

private class ServedIn(private val board: Board, private val room: Rect) {
    private val tall = minOf(room.width * 0.62f, room.height * 0.58f)
    val share: Float = tall / board.side
    val guest: Dot = board.dot(Offset(room.center.x + room.width * 0.12f, room.bottom - board.high * 0.02f))
    val bubble: Rect = run {
        val high = minOf(room.height * 0.3f, room.width * 0.24f)
        Rect(room.left + room.width * 0.04f, room.top, room.right - room.width * 0.04f, room.top + high)
    }

    fun served(nth: Int): Dot = board.dot(
        Offset(room.left + tall * 0.27f, room.bottom - tall * (0.02f + 0.54f * nth)),
    )

    fun mouth(board: Board): Dot = board.middleOf(guest, share)
}

@Composable
private fun Wants(bubble: Rect, look: ServeLook, order: Order, given: Int) {
    val drawn = look.goods[order.kind ?: 0].drawn
    val density = LocalDensity.current
    val side = with(density) { (minOf(bubble.height * 0.74f, bubble.width * 0.9f / (order.count + 1))).toDp() }
    Spacer(Modifier.fillMaxSize().drawBehind { says(bubble) })
    Box(Modifier.within(bubble), Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Letters(order.count.toString(), side * 0.86f)
            repeat(order.count) { nth ->
                if (nth < given) Drawn(drawn, side) else Silhouette(drawn, side, KidsStarDim, alpha = 0.8f)
            }
        }
    }
}

internal fun Modifier.within(place: Rect): Modifier = offset {
    IntOffset(place.left.roundToInt(), place.top.roundToInt())
}.layout { thing, limits ->
    val wide = place.width.roundToInt()
    val high = place.height.roundToInt()
    val placed = thing.measure(limits.copy(minWidth = wide, maxWidth = wide, minHeight = high, maxHeight = high))
    layout(wide, high) { placed.place(0, 0) }
}

private fun DrawScope.says(bubble: Rect) {
    val round = CornerRadius(bubble.height * 0.45f)
    val tail = Offset(bubble.center.x + bubble.width * 0.1f, bubble.bottom)
    drawRoundRect(KidsShade, bubble.topLeft + Offset(0f, bubble.height * 0.05f), bubble.size, round, alpha = 0.2f)
    drawCircle(KidsLight, bubble.height * 0.13f, tail + Offset(0f, bubble.height * 0.06f))
    drawCircle(KidsLight, bubble.height * 0.07f, tail + Offset(bubble.height * 0.08f, bubble.height * 0.28f))
    drawRoundRect(KidsLight, bubble.topLeft, bubble.size, round)
}
