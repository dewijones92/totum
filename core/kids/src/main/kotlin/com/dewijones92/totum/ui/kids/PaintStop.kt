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
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Mixing
import com.dewijones92.totum.kids.NightMarket
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Paint
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.theme.KidsPlate
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsSteel
import kotlin.random.Random

@Composable
internal fun PaintsStop(travels: Travels, look: Look) {
    val hinted = remember { NightMarket.isShown(travels.step(Game.FIND)) }
    var mixing by remember { mutableStateOf(NightMarket.paints(Random)) }
    val practice = LocalPractice.current
    fun word(paint: Int) = Paint.entries[paint].name.lowercase()
    fun pour(nth: Int): Boolean {
        val asked = mixing.asked ?: return false
        val next = mixing.pour(Paint.entries[nth])
        if (next == mixing) {
            travels.say(asked.word.value, after = Noise.NUDGE)
            return false
        }
        val made = if (next.nth > mixing.nth) listOfNotNull(asked.word.value, next.asked?.word?.value) else emptyList()
        travels.say(listOf(word(nth)) + made, after = Noise.SPLASH)
        if (next.done) practice.done(Act.MIX)
        mixing = next
        return true
    }
    val asked = (mixing.asked ?: mixing.wanted.last()).word.value
    WholeStop(travels, look, asked, mixing.done, ground = { MarketNight() }) { board ->
        val bench = remember(board) { Bench(board, Paint.entries.size) }
        val table = remember(board) { TableIn(board, bench.room) }
        mixing.wanted.forEachIndexed { nth, mixed ->
            val side = board.share(table.lantern)
            val colour = MIXED[mixed.ordinal].takeIf { nth <= mixing.nth }
            key(nth) {
                Box(Modifier.standing(board, side) { table.hangs(nth) }, Alignment.Center) {
                    if (nth == mixing.nth) Spacer(Modifier.fillMaxSize().drawBehind { drawCircle(KidsLight) })
                    Hops(now = nth < mixing.nth, look) { Lantern(colour, side * if (nth < mixing.nth) 1f else 0.8f) }
                }
            }
        }
        val wide = board.share(table.share)
        Spacer(
            Modifier.standing(board, wide) { table.foot }.drawBehind {
                bowl(mixing.shown, mixing.asked?.from.takeIf { hinted }.orEmpty().filter { it !in mixing.poured })
            },
        )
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
