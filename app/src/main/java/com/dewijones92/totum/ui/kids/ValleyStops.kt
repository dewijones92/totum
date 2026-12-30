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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.BonePart
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Rubbing
import com.dewijones92.totum.kids.Sorting
import com.dewijones92.totum.kids.Valley
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsFlame
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSeasideSand
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsTrunk
import com.dewijones92.totum.theme.KidsTunnel
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun DigStop(travels: Travels, look: Look) {
    val many = remember { Valley.digging(travels.size) }
    var digging by remember { mutableStateOf(Rubbing(many, RUBBED_ENOUGH)) }
    val spoken = Words.written(travels.clip("bone"))
    WholeStop(travels, look, "bone", digging.done, ground = { GroundAt(Place.VALLEY, look) }) { board ->
        val spots = remember(board) { SAND.take(many).map { board.middleOf(it, 0.24f) } }
        repeat(many) { nth ->
            val side = board.share(0.3f)
            Box(Modifier.standing(board, side) { SAND[nth] }) {
                Hopping(BonePart.entries[nth].drawn, side, nth in digging.clean, look, word = "bone")
                val left = 1f - digging.share(nth)
                Spacer(Modifier.fillMaxSize().drawBehind { if (left > 0f) heap(left) })
            }
        }
        Rubs(
            board = board,
            spots = spots,
            look = RubLook(Act.DIG, KIDS_SAND_TAG, spoken, reach = 0.17f),
            rubbing = { digging },
            onRub = { digging = it },
        ) { _, next ->
            travels.count(next.clean.size, after = Noise.POP)
            travels.tells(Happening.InPlace)
        }
    }
}

private fun DrawScope.heap(left: Float) {
    val wide = size.width * (0.6f + 0.5f * left)
    val high = size.height * 0.95f * left
    val heap = Rect(Offset(center.x - wide / 2, size.height * 1.02f - high), Size(wide, high * 2))
    drawOval(KidsShade, Offset(heap.left, size.height * 0.94f), Size(wide, size.height * 0.12f), alpha = 0.16f)
    drawArc(KidsSeasideSand[1], 180f, 180f, useCenter = true, heap.topLeft, heap.size)
    drawArc(KidsSeasideSand[0], 190f, 120f, useCenter = false, heap.topLeft, heap.size * 0.9f, alpha = 0.7f)
    repeat(7) { nth ->
        val at = heap.topLeft + Offset(wide * (0.2f + 0.1f * nth), high * (0.5f + 0.13f * (nth * 3 % 4)))
        drawCircle(KidsTrunk, size.width * 0.012f, at, alpha = 0.4f)
    }
}

@Composable
internal fun BonesStop(travels: Travels, look: Look) {
    var bones by remember { mutableStateOf(Valley.bones(travels.size, Random)) }
    val word = if (bones.done) "dinosaur" else "bone"
    WholeStop(travels, look, word, bones.done, ground = { GroundAt(Place.VALLEY, look) }) { board ->
        val bench = remember(board) { Bench(board, bones.pieces.size) }
        val body = remember(board) { BodyIn(board, bench.room) }
        val missing = bones.pieces.indices.filter { it !in bones.placed }.map { bones.pieces[it].kind }
        val stomps = rememberLively()
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val up = sin(stomps.at * 3f * PI.toFloat()).coerceAtLeast(0f) * (1f - stomps.at * 0.5f)
                if (bones.done) {
                    translationY = -size.minDimension * (0.02f * (1f + sin(look.clock.floatValue * 6f)) + 0.12f * up)
                }
            },
        ) {
            BonePart.entries.forEach { part ->
                val side = board.share(body.share(part))
                val place = Modifier.standing(board, side) { body.foot(part) }
                if (part.ordinal in missing) {
                    Silhouette(part.drawn, side, KidsTunnel, place, alpha = 0.45f)
                } else {
                    Drawn(part.drawn, side, place)
                }
            }
        }
        if (bones.done) {
            val whole = board.share(body.whole / board.side)
            val place = Modifier.standing(board, whole) { board.dot(bench.room.center + Offset(0f, body.whole / 2)) }
            Spacer(place.toy("dinosaur", onTouch = stomps::touch))
        }
        val puzzle = PuzzleLook(
            act = Act.JOIN,
            tag = KIDS_BONE_TAG,
            word = { "bone" },
            goes = { body.middle(BonePart.entries[it]) },
            atLast = listOf("dinosaur"),
        )
        Puzzling(board, bench, bones, puzzle, travels, { bones = it }) { nth, side ->
            Drawn(BonePart.entries[bones.pieces[nth].kind].drawn, side)
        }
    }
}

private class BodyIn(private val board: Board, room: Rect) {
    val whole = minOf(room.width / 1.14f, room.height * 0.98f)
    private val corner = room.center - Offset(whole / 2, whole / 2)

    fun share(part: BonePart): Float = PARTS.getValue(part).second * whole / board.side

    fun middle(part: BonePart): Dot = board.dot(corner + PARTS.getValue(part).first.let { Offset(it.x, it.y) * whole })

    fun foot(part: BonePart): Dot = middle(part).let { Dot(it.x, it.y + share(part) * board.side / 2 / board.high) }

    private companion object {
        val PARTS = mapOf(
            BonePart.RIBS to (Dot(0.58f, 0.52f) to 0.44f),
            BonePart.LEGS to (Dot(0.58f, 0.74f) to 0.44f),
            BonePart.TAIL to (Dot(0.9f, 0.58f) to 0.36f),
            BonePart.NECK to (Dot(0.28f, 0.32f) to 0.36f),
            BonePart.SKULL to (Dot(0.09f, 0.16f) to 0.26f),
        )
    }
}

@Composable
internal fun FeedStop(travels: Travels, look: Look) {
    val shows = remember { Valley.foodIsShown(travels.step(Game.FIND)) }
    var meal by remember { mutableStateOf(Valley.meal(travels.size, Random)) }
    fun food(nth: Int) = Valley.FOOD[meal.pieces[nth].kind]
    val asked = meal.asked?.let { food(it).word.value } ?: "dinosaur"
    WholeStop(travels, look, asked, meal.done, ground = { GroundAt(Place.VALLEY, look) }) { board ->
        val bench = remember(board) { Bench(board, meal.pieces.size) }
        val eaters = remember(board) { EatersIn(board, bench.room) }
        repeat(Valley.DINOSAURS) { nth ->
            val side = board.share(eaters.share(nth))
            Box(Modifier.standing(board, side) { eaters.foot(nth) }) {
                Hopping(EATERS[nth], side, now = meal.hasFed(nth), look, noise = Noise.CRACK)
            }
        }
        val waits = meal.asked
        if (waits != null) {
            val side = board.share(0.24f)
            val shown = if (shows) food(waits).drawn else "👂"
            Box(
                Modifier.standing(board, side) { eaters.over(waits) }.drawBehind { thinks() },
                Alignment.Center,
            ) { Drawn(shown, side * 0.6f) }
        }
        val puzzle = PuzzleLook(
            act = Act.FEED,
            tag = KIDS_FOOD_TAG,
            word = { food(it).word.value },
            goes = eaters::middle,
            reach = 0.5f,
        )
        Puzzling(board, bench, meal, puzzle, travels, { meal = it }) { nth, side -> Drawn(food(nth).drawn, side) }
    }
}

private fun Sorting.hasFed(place: Int): Boolean = placed.any { pieces[it].goesTo == place }

private fun DrawScope.thinks() {
    drawCircle(KidsLight, size.width * 0.48f)
    drawCircle(KidsLight, size.width * 0.08f, Offset(size.width * 0.42f, size.height * 1.02f))
}

private class EatersIn(private val board: Board, private val room: Rect) {
    private val whole = minOf(room.width, room.height * 1.3f)
    private val lifted = ((room.height - whole) * 0.45f).coerceIn(board.high * 0.02f, room.height * 0.2f)

    fun share(nth: Int): Float = SIZES[nth] * whole / board.side

    private fun footAt(nth: Int) =
        Offset(room.center.x + (ACROSS[nth] - 0.5f) * whole, room.bottom - lifted)

    fun foot(nth: Int): Dot = board.dot(footAt(nth))

    fun middle(nth: Int): Dot = board.dot(footAt(nth) - Offset(0f, SIZES[nth] * whole / 2))

    fun over(nth: Int): Dot = board.dot(
        (footAt(nth) - Offset(0f, SIZES[nth] * whole * 0.96f)).let { Offset(it.x, maxOf(it.y, board.side * 0.25f)) },
    )

    private companion object {
        val SIZES = listOf(0.24f, 0.33f, 0.42f)
        val ACROSS = listOf(0.12f, 0.42f, 0.79f)
    }
}

@Composable
internal fun EggStop(travels: Travels, look: Look) {
    val inside = remember { Valley.hatch(travels.voyage.ride) }
    var warm by remember { mutableStateOf(Rubbing(inside.size, RUBBED_ENOUGH * 1.4f)) }
    val spoken = Words.written(travels.clip("egg"))
    WholeStop(travels, look, "egg", warm.done, ground = { GroundAt(Place.VALLEY, look) }) { board ->
        val spots = remember(board) { NESTS.map { board.middleOf(it, 0.3f) } }
        inside.forEachIndexed { nth, baby ->
            key(nth) { InTheNest(board, nth, baby, warm.share(nth), look) }
        }
        Rubs(
            board = board,
            spots = spots,
            look = RubLook(Act.HATCH, KIDS_NEST_TAG, spoken, reach = 0.19f),
            rubbing = { warm },
            onRub = { warm = it },
        ) { nth, _ ->
            travels.say(inside[nth].word.value, after = Noise.CRACK)
            travels.tells(Happening.InPlace)
        }
    }
}

@Composable
private fun InTheNest(board: Board, nth: Int, baby: Passenger.Ours, warm: Float, look: Look) {
    val side = board.share(0.32f)
    val hatched = warm >= 1f
    Box(
        Modifier.standing(board, side) { NESTS[nth] }.testTag("$KIDS_BABY_TAG$nth-${if (hatched) "out" else "in"}")
            .drawBehind { drawCircle(KidsFlame, size.width * (0.4f + 0.2f * warm), alpha = 0.55f * warm) },
        Alignment.BottomCenter,
    ) {
        if (hatched) {
            Drawn("shell", side * 0.8f)
            Hopping(baby.drawn, side * 0.85f, now = true, look)
        } else {
            Drawn(
                "🥚",
                side * 0.9f,
                Modifier.graphicsLayer { rotationZ = sin(look.clock.floatValue * (5f + 9f * warm) + nth) * 9f * warm },
            )
            Spacer(Modifier.fillMaxSize().drawBehind { if (warm > 0.45f) crack(warm) })
        }
    }
}

private fun DrawScope.crack(warm: Float) {
    val zigzag = listOf(0.3f to 0.5f, 0.4f to 0.42f, 0.5f to 0.54f, 0.6f to 0.42f, 0.7f to 0.52f)
        .map { (x, y) -> Offset(size.width * x, size.height * y) }
    val shown = ((warm - 0.45f) / 0.5f * (zigzag.size - 1)).toInt() + 1
    zigzag.zipWithNext().take(shown).forEach { (from, to) -> drawLine(KidsTrunk, from, to, size.width * 0.02f) }
}

private val SAND = listOf(Dot(0.18f, 0.7f), Dot(0.52f, 0.6f), Dot(0.84f, 0.72f), Dot(0.33f, 0.98f), Dot(0.68f, 0.98f))
private val NESTS = listOf(Dot(0.18f, 0.94f), Dot(0.5f, 0.8f), Dot(0.82f, 0.94f))
private val EATERS = listOf("🦖", "🦕", "🦖")
internal const val KIDS_SAND_TAG = "kids-sand"
internal const val KIDS_BONE_TAG = "kids-bone-"
internal const val KIDS_FOOD_TAG = "kids-food-"
internal const val KIDS_NEST_TAG = "kids-nest"
internal const val KIDS_BABY_TAG = "kids-baby-"
