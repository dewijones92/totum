@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Mixing
import com.dewijones92.totum.kids.NightMarket
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Paint
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.theme.KidsPlate
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsSteel
import kotlin.math.PI
import kotlin.random.Random

@Composable
internal fun PaintsStop(travels: Travels, look: Look) {
    val hinted = remember { NightMarket.isShown(travels.step(Game.FIND)) }
    var mixing by remember { mutableStateOf(NightMarket.paints(travels.size, Random)) }
    val practice = LocalPractice.current
    fun word(paint: Int) = Paint.entries[paint].name.lowercase()
    fun pour(nth: Int): Boolean {
        val asked = mixing.asked ?: return false
        val next = mixing.pour(Paint.entries[nth])
        if (next == mixing) {
            travels.say(asked.word.value, after = Noise.NUDGE)
            return false
        }
        travels.say(word(nth), after = Noise.SPLASH)
        mixing = next
        return true
    }
    fun stir(at: Dot, middle: Dot) {
        val asked = mixing.asked ?: return
        val next = mixing.stir(at, middle)
        if (next.nth > mixing.nth) {
            travels.say(listOfNotNull(asked.word.value, next.asked?.word?.value), after = Noise.POP)
            travels.tells(Happening.InPlace)
        }
        if (next.done) practice.done(Act.MIX)
        mixing = next
    }
    val asked = (mixing.asked ?: mixing.wanted.last()).word.value
    WholeStop(travels, look, asked, mixing.done, ground = { MarketNight() }) { board ->
        val bench = remember(board) { Bench(board, Paint.entries.size) }
        val table = remember(board) { TableIn(board, bench.room) }
        WhatIsMixed(board, table, mixing, look)
        val wide = board.share(table.share)
        val bowl = Modifier.standing(board, wide) { table.foot }
        val now = mixing
        if (now.full) {
            Paint.entries.forEach { Pot(it, board, bench) }
            val lifts = { mixing = mixing.lifted() }
            StirredByHand(board, table.rim, now.nth, now.stirring.enough, ::stir, lifts) { turned ->
                Spacer(bowl.testTag(KIDS_PAINT_BOWL_TAG).drawBehind { stirredBowl(now, turned) })
            }
            return@WholeStop
        }
        val needs = mixing.asked?.from.takeIf { hinted }.orEmpty().filter { it !in mixing.poured }
        Spacer(bowl.drawBehind { bowl(mixing.shown, needs) })
        if (now.done) return@WholeStop
        val into = board.middleOf(table.foot, table.share)
        val asks = Asks(mixing.nth to mixing.poured.size, mixing.next?.ordinal, into) {
            mixing.pour(Paint.entries[it]) != mixing
        }
        val offers = OfferLook(Act.MIX, KIDS_POT_TAG, ::word)
        Offering(board, bench, Paint.entries.size, asks, offers, travels, ::pour) { nth, _ ->
            Spacer(Modifier.fillMaxSize().drawBehind { pot(Paint.entries[nth].colour) })
        }
    }
}

@Composable
private fun WhatIsMixed(board: Board, table: TableIn, mixing: Mixing, look: Look) {
    val side = board.share(table.lantern)
    mixing.wanted.forEachIndexed { nth, mixed ->
        val colour = MIXED[mixed.ordinal].takeIf { nth <= mixing.nth }
        key(nth) {
            Box(Modifier.standing(board, side) { table.hangs(nth) }, Alignment.Center) {
                if (nth == mixing.nth) Spacer(Modifier.fillMaxSize().drawBehind { drawCircle(KidsLight) })
                Hops(now = nth < mixing.nth, look, word = mixed.word.value, noise = Noise.CHIME) {
                    Lantern(colour, side * if (nth < mixing.nth) 1f else 0.8f)
                }
            }
        }
    }
}

@Composable
private fun Pot(paint: Paint, board: Board, bench: Bench) {
    val side = maxOf(board.share(bench.share), 64.dp)
    Spacer(Modifier.standing(board, side) { bench.waits(paint.ordinal) }.drawBehind { pot(paint.colour) })
}

private val Paint.colour: Color
    get() = when (this) {
        Paint.RED -> KidsPaints[0]
        Paint.YELLOW -> KidsPaints[1]
        Paint.BLUE -> KidsPaints[3]
    }

private val Mixing.shown: Color?
    get() = poured.singleOrNull()?.colour ?: wanted.getOrNull(nth - 1)?.let { MIXED[it.ordinal] }

private class TableIn(private val board: Board, private val room: Rect) {
    private val bowl = minOf(room.width * 0.66f, room.height * 0.56f)
    private val hung = minOf(room.width / 3.2f, room.height * 0.36f)
    val share: Float = bowl / board.side
    val lantern: Float = hung / board.side
    val foot: Dot = board.dot(Offset(room.center.x, room.bottom - room.height * 0.02f))

    val rim: Rect
        get() {
            val middle = board.spot(foot) - Offset(0f, bowl * (1f - RIM))
            val size = Size(bowl, bowl * 0.36f)
            return Rect(middle - Offset(size.width / 2, size.height / 2), size)
        }

    fun hangs(nth: Int): Dot =
        board.dot(Offset(room.center.x + (nth - 1) * room.width / 3.1f, room.top + hung * 1.06f))
}

private fun DrawScope.bowl(paint: Color?, needs: List<Paint>) {
    val rim = Size(size.width, size.height * 0.36f)
    val top = Offset(0f, size.height * 0.24f)
    val shadow = Size(rim.width * 0.8f, size.height * 0.12f)
    drawOval(KidsShade, Offset(size.width * 0.1f, size.height * 0.88f), shadow, alpha = 0.3f)
    val deep = Size(size.width, size.height * 1.08f)
    drawArc(KidsSteel[1], 0f, 180f, useCenter = true, Offset(0f, -size.height * 0.12f), deep)
    drawOval(KidsPlate, top, rim)
    val inside = Offset(size.width * 0.07f, size.height * 0.29f)
    val mixture = Size(size.width * 0.86f, size.height * 0.26f)
    drawOval(paint ?: KidsSteel[0], inside, mixture)
    val shine = inside + Offset(mixture.width * 0.18f, mixture.height * 0.2f)
    if (paint != null) drawOval(KidsLight, shine, mixture * 0.2f, alpha = 0.6f)
    needs.forEachIndexed { nth, one ->
        val at = Offset(center.x + (nth - (needs.size - 1) / 2f) * size.width * 0.26f, size.height * 0.72f)
        drawCircle(KidsLight, size.width * 0.115f, at)
        drawCircle(one.colour, size.width * 0.09f, at)
    }
}

private fun DrawScope.stirredBowl(mixing: Mixing, turned: Float) {
    val (one, other) = mixing.poured.map { it.colour }
    val made = MIXED[checkNotNull(mixing.asked).ordinal]
    bowl(one, needs = emptyList())
    val round = Size(size.width * 0.86f, size.height * 0.26f)
    val middle = Offset(size.width * 0.5f, size.height * RIM)
    val corner = middle - Offset(round.width / 2, round.height / 2)
    drawArc(other, turned * A_HALF_TURN / PI.toFloat(), A_HALF_TURN, useCenter = true, corner, round)
    drawOval(made, corner, round, alpha = mixing.stirring.share)
    spoon(middle, round, turned)
}

private fun DrawScope.pot(colour: Color) {
    val round = CornerRadius(size.width * 0.1f)
    val body = Size(size.width * 0.72f, size.height * 0.62f)
    val corner = Offset(size.width * 0.14f, size.height * 0.34f)
    drawOval(KidsShade, Offset(corner.x, size.height * 0.9f), Size(body.width, size.height * 0.1f), alpha = 0.3f)
    drawRoundRect(KidsSteel[0], corner, body, round)
    drawRect(colour, corner + Offset(0f, body.height * 0.28f), Size(body.width, body.height * 0.46f))
    val rim = Size(size.width * 0.8f, size.height * 0.24f)
    drawOval(KidsSteel[1], Offset(size.width * 0.1f, size.height * 0.22f), rim)
    drawOval(colour, Offset(size.width * 0.15f, size.height * 0.245f), rim * 0.875f)
    drawCircle(colour, size.width * 0.07f, Offset(size.width * 0.3f, size.height * 0.46f))
}

internal const val KIDS_POT_TAG = "kids-pot-"
internal const val KIDS_PAINT_BOWL_TAG = "kids-bowl-of-paint"
private const val RIM = 0.42f
private const val A_HALF_TURN = 180f
