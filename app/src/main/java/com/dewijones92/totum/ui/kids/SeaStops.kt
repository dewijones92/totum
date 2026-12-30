@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.SeaAndSky
import com.dewijones92.totum.kids.Tracing
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun WhalesStop(travels: Travels, look: Look) {
    var serving by remember { mutableStateOf(SeaAndSky.hungry(travels.size, Random)) }
    val asked = serving.asked?.let(FISH::asks) ?: listOf("whale")
    WholeStop(
        travels = travels,
        look = look,
        asked = if (serving.done) "whale" else "fish",
        done = serving.done,
        first = listOf("whale") + asked,
        ground = { Sea(look, from = 0.3f) },
    ) { board -> Serves(board, serving, FISH, travels, look) { serving = it } }
}

private val FISH = ServeLook(
    act = Act.FISH,
    tag = KIDS_FISH_TAG,
    goods = listOf(Passenger.Ours("🐟", WordId("fish"))),
    guests = List(size = 3) { "🐳" },
    noise = Noise.SPLASH,
    looksLeft = true,
)

@Composable
internal fun TraceStop(travels: Travels, look: Look) {
    var ways by remember { mutableStateOf(SeaAndSky.ways(travels.size, travels.voyage.ride)) }
    val nth = ways.indexOfFirst { !it.done }
    val practice = LocalPractice.current
    fun now(to: (Tracing) -> Tracing) {
        val at = ways.indexOfFirst { !it.done }
        if (at < 0) return
        val next = to(ways[at])
        if (next == ways[at]) return
        ways = ways.mapIndexed { each, way -> if (each == at) next else way }
        if (!next.done) return
        travels.count(at + 1, after = Noise.SPLASH)
        travels.tells(Happening.InPlace)
        if (at == ways.lastIndex) practice.done(Act.TRACE)
    }
    WholeStop(travels, look, "boat", nth < 0, ground = { Sea(look, from = 0.16f) }) { board ->
        val water = remember(board) { WaterIn(board) }
        val shown = if (nth < 0) ways.lastIndex else nth
        val way = ways[shown]
        Spacer(
            Modifier.fillMaxSize().drawBehind { dotted(way.way.map(water::spot), way.reached, board.side) },
        )
        Sailing(board, water, way, shown, look)
        if (nth < 0) return@WholeStop
        val spoken = Words.written(travels.clip("boat"))
        Followed(board, KIDS_WATER_TAG, spoken, onTouch = { now { it.onward(A_STRETCH) } }) { _, to ->
            now { it.to(water.unit(to)) }
        }
        val from = board.dot(water.spot(way.now))
        val to = board.dot(water.spot(way.way[minOf(way.reached + A_STRETCH, way.way.lastIndex)]))
        val afloat = board.dot(water.spot(way.now) + Offset(0f, board.side * 0.06f))
        val boat = Ringed(afloat, board.share(0.2f))
        Helping(nth to way.reached / A_STRETCH, board, from, to, Act.TRACE, boat) { now { it.onward(A_STRETCH) } }
    }
}

private val Tracing.now: Dot get() = way[(reached - 1).coerceAtLeast(0)]

@Composable
private fun Sailing(board: Board, water: WaterIn, way: Tracing, nth: Int, look: Look) {
    val end = board.share(0.17f)
    val there = board.dot(water.spot(way.way.last()) + Offset(0f, board.side * 0.085f))
    Hopping(HARBOURS[nth % HARBOURS.size], end, way.done, look, Modifier.standing(board, end) { there })
    val side = board.share(0.2f)
    val clock = look.clock
    val sails = Modifier.standing(board, side) { board.dot(water.spot(way.now) + Offset(0f, board.side * 0.06f)) }
        .testTag(KIDS_HERO_TAG)
        .graphicsLayer { rotationZ = sin(clock.floatValue * 2f) * 5f }
    Hopping(BOATS[nth % BOATS.size], side, now = false, look, sails, word = "boat", noise = Noise.SPLASH)
}

private class WaterIn(board: Board) {
    private val room = Rect(board.wide * 0.1f, board.high * 0.22f, board.wide * 0.9f, board.high * 0.9f)

    fun spot(at: Dot): Offset = room.topLeft + Offset(at.x * room.width, at.y * room.height)

    fun unit(at: Offset): Dot = (at - room.topLeft).let { Dot(it.x / room.width, it.y / room.height) }
}

private fun DrawScope.dotted(way: List<Offset>, reached: Int, side: Float) = way.forEachIndexed { nth, at ->
    val sailed = nth < reached
    drawCircle(KidsLight, side * if (sailed) 0.024f else 0.016f, at, alpha = if (sailed) 1f else 0.85f)
    if (sailed) drawCircle(KidsSun, side * 0.017f, at) else drawCircle(KidsGold, side * 0.009f, at)
}

private val BOATS = listOf("boat red", "boat yellow", "boat green", "boat blue")
private val HARBOURS = listOf("🐚", "🐳", "castle", "🚩")
internal const val KIDS_FISH_TAG = "kids-fish-"
internal const val KIDS_WATER_TAG = "kids-water"
internal const val A_STRETCH = 9
