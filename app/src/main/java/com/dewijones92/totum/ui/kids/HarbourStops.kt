@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Harbour
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Rubbing
import com.dewijones92.totum.kids.Sorting
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsCounter
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapIsland
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.theme.KidsSeasideSea
import com.dewijones92.totum.theme.KidsSeasideSky
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsTrunk
import com.dewijones92.totum.theme.KidsTunnel
import com.dewijones92.totum.theme.KidsWagons
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun BridgeStop(travels: Travels, look: Look) {
    var gaps by remember { mutableStateOf(Harbour.bridge(travels.step(Game.FIND), Random)) }
    val rolls = remember { Animatable(0f) }
    fun shape(nth: Int) = Harbour.SHAPES[gaps.pieces[nth].kind]
    val asked = gaps.asked?.let { shape(it).word.value } ?: "bridge"
    WholeStop(
        travels = travels,
        look = look,
        asked = asked,
        done = gaps.done,
        ends = {
            travels.say("bridge", after = Noise.TOOT)
            rolls.animateTo(1f, tween(CROSSES_MS, easing = FastOutSlowInEasing))
        },
        ground = { Sea(look, from = 0.5f) },
    ) { board ->
        val bench = remember(board) { Bench(board, gaps.pieces.size) }
        val deck = remember(board) { DeckIn(board, bench.room, gaps.pieces.size) }
        Spacer(Modifier.fillMaxSize().drawBehind { with(deck) { planks() } })
        gaps.pieces.forEachIndexed { nth, piece ->
            val side = board.share(deck.share)
            val place = Modifier.standing(board, side) { deck.foot(checkNotNull(piece.goesTo)) }
            if (nth in gaps.placed) {
                Drawn(shape(nth).drawn, side, place)
            } else {
                Silhouette(shape(nth).drawn, side, KidsTunnel, place, alpha = 0.6f)
            }
        }
        if (gaps.done) {
            val side = board.share(0.34f)
            Drawn(
                "🚂",
                side,
                Modifier.standing(board, side) { deck.along(rolls.value) }.graphicsLayer { scaleX = -1f },
            )
        }
        val puzzle = PuzzleLook(
            act = Act.SHAPES,
            tag = KIDS_SHAPE_TAG,
            word = { shape(it).word.value },
            goes = { place -> board.middleOf(deck.foot(place), deck.share) },
        )
        Puzzling(board, bench, gaps, puzzle, travels, { gaps = it }) { nth, side ->
            Drawn(shape(nth).drawn, side * 0.9f)
        }
    }
}

private class DeckIn(private val board: Board, private val room: Rect, private val many: Int) {
    private val gap = minOf(room.width / many, board.side * 0.27f)
    private val middle = room.top + room.height * 0.6f
    val share: Float = gap * 0.84f / board.side

    private fun across(nth: Int) = room.center.x + (nth - (many - 1) / 2f) * gap

    fun foot(nth: Int): Dot = board.dot(Offset(across(nth), middle + gap * 0.42f))

    fun along(share: Float): Dot = Dot(-0.2f + 1.4f * share, (middle - gap * 0.52f) / board.high)

    fun DrawScope.planks() {
        val top = middle - gap * 0.55f
        val left = -size.width
        repeat(many + 1) { nth ->
            val x = across(nth) - gap / 2 - gap * 0.07f
            drawRect(KidsTrunk, Offset(x, middle), Size(gap * 0.14f, size.height))
        }
        drawRoundRect(KidsShade, Offset(left, top + gap * 0.08f), Size(size.width * 3, gap * 1.1f), alpha = 0.2f)
        drawRoundRect(KidsCounter[0], Offset(left, top), Size(size.width * 3, gap * 1.1f), CornerRadius(gap * 0.1f))
        drawRect(KidsCounter[1], Offset(left, top), Size(size.width * 3, gap * 0.08f))
    }
}

@Composable
internal fun BoatsStop(travels: Travels, look: Look) {
    var boats by remember { mutableStateOf(Harbour.boats(travels.step(Game.FIND), Random)) }
    fun colour(nth: Int) = Harbour.BOATS[boats.pieces[nth].kind]
    val asked = boats.asked?.let { colour(it).word.value } ?: "boat"
    WholeStop(travels, look, asked, boats.done, ground = { Sea(look, from = 0.24f) }) { board ->
        val bench = remember(board) { Bench(board, boats.pieces.size) }
        val quay = remember(board) { QuayIn(board, bench.room, boats.places.size) }
        val clock = look.clock
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val seconds = clock.floatValue
                repeat(boats.places.size) { nth -> buoy(board.spot(quay.buoy(nth)), quay.side, nth, seconds) }
            },
        )
        boats.placed.sorted().forEach { nth ->
            val side = board.share(quay.side * 0.8f / board.side)
            val second = boats.pieces.indices.any { it < nth && it in boats.placed && boats.goesWith(it, nth) }
            Drawn(
                colour(nth).drawn,
                side,
                Modifier.standing(board, side) { quay.boat(boats.pieces[nth].kind, second) }
                    .graphicsLayer { rotationZ = sin(clock.floatValue * 1.6f + nth) * 4f },
            )
        }
        val puzzle = PuzzleLook(
            act = Act.COLOURS,
            tag = KIDS_BOAT_TAG,
            word = { colour(it).word.value },
            goes = quay::middle,
            noise = Noise.SPLASH,
        )
        Puzzling(board, bench, boats, puzzle, travels, { boats = it }) { nth, side ->
            Drawn(colour(nth).drawn, side * 0.94f)
        }
    }
}

private fun Sorting.goesWith(one: Int, other: Int) = pieces[one].goesTo == pieces[other].goesTo

private class QuayIn(private val board: Board, private val room: Rect, private val many: Int) {
    val side = minOf(room.width / many, room.height * 0.5f)
    private val top = room.top + (room.height - side * 3.2f).coerceAtLeast(0f) * 0.35f

    private fun across(nth: Int) = room.center.x + (nth - (many - 1) / 2f) * room.width / many

    fun buoy(nth: Int): Dot = board.dot(Offset(across(nth), top + side * 0.35f))

    fun boat(nth: Int, second: Boolean): Dot {
        val (aside, below) = if (second) 0.16f to 1.75f else 0f to 1.35f
        return board.dot(Offset(across(nth) + side * aside, top + side * below))
    }

    fun middle(nth: Int): Dot = board.dot(Offset(across(nth), top + side * 0.85f))
}

private fun DrawScope.buoy(at: Offset, side: Float, nth: Int, seconds: Float) {
    val afloat = at + Offset(0f, sin(seconds * 1.7f + nth) * side * 0.03f)
    drawOval(KidsShade, afloat + Offset(-side * 0.28f, side * 0.17f), Size(side * 0.56f, side * 0.14f), alpha = 0.16f)
    drawCircle(KidsLight, side * 0.27f, afloat)
    drawCircle(KidsPaints[nth], side * 0.24f, afloat)
    drawCircle(KidsLight, side * 0.15f, afloat, style = Stroke(side * 0.05f))
}

@Composable
internal fun Sea(look: Look, from: Float) = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawBehind {
        val top = size.height * from
        drawRect(Brush.verticalGradient(KidsSeasideSky, endY = top), size = Size(size.width, top + 1f))
        val far = Size(size.width * 0.5f, unitOf(size) * 0.2f)
        drawOval(KidsMapSand, Offset(size.width * 0.62f, top - far.height * 0.42f), far)
        drawOval(KidsMapIsland, Offset(size.width * 0.64f, top - far.height * 0.5f), far * 0.96f)
        val water = Brush.verticalGradient(listOf(KidsMapSea, KidsSeasideSea[1]), top, size.height)
        drawRect(water, Offset(0f, top), Size(size.width, size.height - top))
        val seconds = look.clock.floatValue
        repeat(WAVES) { nth ->
            val x = ((nth * 0.23f + seconds * 0.01f * (1 + nth % 3)).mod(1.2f) - 0.1f) * size.width
            val y = top + (size.height - top) * (0.08f + 0.9f * (nth * 7 % WAVES) / WAVES)
            val wide = size.width * 0.07f
            drawRoundRect(KidsLight, Offset(x, y), Size(wide, wide * 0.1f), CornerRadius(wide * 0.05f), alpha = 0.4f)
        }
    },
)

@Composable
internal fun WashStop(travels: Travels, look: Look) {
    val many = remember { Harbour.mud(travels.step(Game.COUNT)) }
    var washing by remember { mutableStateOf(Rubbing(many, RUBBED_ENOUGH)) }
    val spoken = Words.written(travels.clip("soap"))
    val asked = if (washing.done) "train" else "soap"
    WholeStop(travels, look, asked, washing.done, ground = { GroundAt(Place.SEASIDE, look) }) { board ->
        val side = board.share(0.9f)
        val corner = Offset(board.wide / 2 - board.side * 0.45f, board.high * 0.97f - board.side * 0.9f)
        val spots = remember(board) {
            MUD.take(many).map { board.dot(corner + Offset(it.x, it.y) * (board.side * 0.9f)) }
        }
        Hopping("🚂", side, washing.done, look, Modifier.standing(board, side) { Dot(0.5f, 0.97f) })
        val clock = look.clock
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                spots.forEachIndexed { nth, at ->
                    val share = washing.share(nth)
                    if (share < 1f) mud(board.spot(at), board.side * 0.13f, 1f - share, nth)
                    if (share > 0f) foam(board.spot(at), board.side * 0.12f, share, clock.floatValue + nth)
                }
            },
        )
        Rubs(
            board = board,
            spots = spots,
            look = RubLook(Act.WASH, KIDS_MUD_TAG, spoken, reach = 0.16f),
            rubbing = { washing },
            onRub = { washing = it },
        ) { _, next ->
            val number = Words.numbers[next.clean.size - 1].id.value
            travels.say(listOfNotNull(number, "train".takeIf { next.done }), after = Noise.SPLASH)
            travels.tells(Happening.InPlace)
        }
    }
}

private fun DrawScope.mud(at: Offset, round: Float, left: Float, seed: Int) {
    drawCircle(KidsTrunk, round * 0.62f, at, alpha = 0.92f * left)
    repeat(7) { nth ->
        val angle = nth * 2 * PI.toFloat() / 7 + seed
        val away = Offset(cos(angle), sin(angle)) * round * (0.55f + 0.2f * ((nth + seed) % 3))
        drawCircle(KidsTrunk, round * (0.2f + 0.08f * (nth % 3)), at + away, alpha = 0.92f * left)
    }
}

private fun DrawScope.foam(at: Offset, round: Float, share: Float, seconds: Float) {
    val here = sin(share * PI.toFloat() * 0.92f)
    repeat(9) { nth ->
        val angle = nth * 2.4f
        val away = Offset(cos(angle), sin(angle)) * round * (0.25f + 0.09f * nth)
        val floats = Offset(0f, -round * 0.25f * ((seconds * 0.5f + nth * 0.13f) % 1f))
        drawCircle(KidsLight, round * (0.16f + 0.05f * (nth % 4)), at + away + floats, alpha = 0.9f * here)
    }
}

@Composable
internal fun TowerStop(travels: Travels, look: Look) {
    var tower by remember { mutableStateOf(Harbour.tower(travels.step(Game.COUNT), Random)) }
    WholeStop(travels, look, "castle", tower.done, ground = { GroundAt(Place.SEASIDE, look) }) { board ->
        val bench = remember(board) { Bench(board, tower.pieces.size, pairs = true) }
        val walls = remember(board) { WallsIn(board, bench.room, tower.pieces.size) }
        tower.placed.forEach { nth ->
            Block(nth, walls.wide(nth), walls.tall, walls.corner(nth), Modifier.testTag("$KIDS_WALL_TAG$nth"))
        }
        if (tower.done) {
            val side = board.share(0.2f)
            Hopping("🚩", side, now = true, look, Modifier.standing(board, side) { walls.top(tower.pieces.size) })
        }
        val puzzle = PuzzleLook(
            act = Act.STACK,
            tag = KIDS_BLOCK_TAG,
            word = { Words.numbers[it].id.value },
            goes = { walls.top(tower.placed.size) },
            reach = 0.6f,
            asksOn = false,
            atLast = listOf("castle", "flag"),
        )
        Puzzling(board, bench, tower, puzzle, travels, { tower = it }) { nth, side ->
            val px = with(LocalDensity.current) { side.toPx() }
            val scale = px / walls.wide(0)
            Block(nth, walls.wide(nth) * scale, walls.tall * scale, corner = null, Modifier)
        }
    }
}

private class WallsIn(private val board: Board, private val room: Rect, private val many: Int) {
    private val widest = minOf(room.width * 0.86f, board.side * 0.62f)
    val tall = minOf(room.height * 0.74f / many, widest * 0.36f)

    fun wide(nth: Int): Float = widest * (1f - 0.62f * nth / (many - 1))

    fun corner(nth: Int) = Offset(room.center.x - wide(nth) / 2, room.bottom - board.high * 0.03f - tall * (nth + 1))

    fun top(done: Int): Dot = board.dot(Offset(room.center.x, room.bottom - board.high * 0.03f - tall * done))
}

@Composable
private fun Block(nth: Int, wide: Float, tall: Float, corner: Offset?, modifier: Modifier) {
    val density = LocalDensity.current
    val placed = corner?.let { Modifier.offset { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } } ?: Modifier
    val size = with(density) { Modifier.size(wide.toDp(), tall.toDp()) }
    Spacer(placed.then(size).then(modifier).drawBehind { wall(nth) })
}

private fun DrawScope.wall(nth: Int) {
    val colours = KidsWagons[nth % KidsWagons.size]
    val tooth = size.height * 0.2f
    val body = Size(size.width, size.height - tooth)
    drawRect(Brush.verticalGradient(colours), Offset(0f, tooth), body)
    val step = size.width / 5
    repeat(3) { drawRect(colours.first(), Offset(step * 2 * it, 0f), Size(step, tooth * 1.1f)) }
    val door = Size(size.height * 0.26f, size.height * 0.42f)
    val round = CornerRadius(door.width / 2)
    drawRoundRect(KidsTunnel, Offset(center.x - door.width / 2, size.height * 0.4f), door, round, alpha = 0.75f)
    drawRect(KidsLight, Offset(0f, tooth), Size(size.width, size.height * 0.05f), alpha = 0.5f)
}

private val MUD = listOf(Dot(0.3f, 0.5f), Dot(0.72f, 0.6f), Dot(0.5f, 0.78f), Dot(0.55f, 0.36f), Dot(0.24f, 0.8f))
internal const val KIDS_SHAPE_TAG = "kids-shape-"
internal const val KIDS_BOAT_TAG = "kids-boat-"
internal const val KIDS_MUD_TAG = "kids-mud"
internal const val KIDS_BLOCK_TAG = "kids-block-"
internal const val KIDS_WALL_TAG = "kids-wall-"
private const val CROSSES_MS = 2_200
private const val WAVES = 11
