@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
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
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun BridgeStop(travels: Travels, look: Look) {
    var gaps by remember { mutableStateOf(Harbour.bridge(travels.size, Random)) }
    val rolls = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun crossesAgain() {
        scope.launch {
            rolls.animateTo(1f, tween(CROSSES_MS / 2, easing = FastOutLinearInEasing))
            rolls.snapTo(0f)
            rolls.animateTo(ON_THE_BRIDGE, tween(CROSSES_MS, easing = FastOutSlowInEasing))
        }
    }
    fun shape(nth: Int) = Harbour.SHAPES[gaps.pieces[nth].kind]
    val asked = gaps.asked?.let { shape(it).word.value } ?: "bridge"
    WholeStop(
        travels = travels,
        look = look,
        asked = asked,
        done = gaps.done,
        ends = {
            travels.say("bridge", after = Noise.TOOT)
            rolls.animateTo(ON_THE_BRIDGE, tween(CROSSES_MS, easing = FastOutSlowInEasing))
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
                key(nth) { Hopping(shape(nth).drawn, side, false, look, place, shape(nth).word.value) }
            } else {
                Silhouette(shape(nth).drawn, side, KidsTunnel, place, alpha = 0.6f)
            }
        }
        if (gaps.done) {
            val side = board.share(0.34f)
            val place = Modifier.standing(board, side) { deck.along(rolls.value) }.graphicsLayer { scaleX = -1f }
            Hopping("🚂", side, now = false, look, place, noise = Noise.TOOT, onTouch = ::crossesAgain)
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
    var boats by remember { mutableStateOf(Harbour.boats(travels.size, Random)) }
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
            val bobs = Modifier.standing(board, side) { quay.boat(boats.pieces[nth].kind, second) }
                .graphicsLayer { rotationZ = sin(clock.floatValue * 1.6f + nth) * 4f }
            key(nth) {
                Hopping(colour(nth).drawn, side, false, look, bobs, colour(nth).word.value, Noise.SPLASH)
            }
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
    private val top = room.top + maxOf((room.height - side * 3.2f) * 0.6f, board.side * 0.07f)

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
    val many = remember { Harbour.mud(travels.size) }
    var washing by remember { mutableStateOf(Rubbing(many, RUBBED_ENOUGH)) }
    val spoken = Words.written(travels.clip("soap"))
    val asked = if (washing.done) "train" else "soap"
    WholeStop(travels, look, asked, washing.done, ground = { GroundAt(Place.SEASIDE, look) }) { board ->
        val side = board.share(0.9f)
        val corner = Offset(board.wide / 2 - board.side * 0.45f, board.high * 0.97f - board.side * 0.9f)
        val spots = remember(board) {
            MUD.take(many).map { board.dot(corner + Offset(it.x, it.y) * (board.side * 0.9f)) }
        }
        val shines = Modifier.standing(board, side) { Dot(0.5f, 0.97f) }
        val blows = rememberLively()
        Hopping("🚂", side, washing.done, look, shines, noise = Noise.TOOT, onTouch = blows::touch)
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
        Spacer(Modifier.fillMaxSize().drawBehind { bubbles(corner, board.side * 0.9f, blows.at) })
        Rubs(
            board = board,
            spots = spots,
            look = RubLook(Act.WASH, KIDS_MUD_TAG, spoken, reach = 0.16f) { finger -> Sponge(board, finger) },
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

private fun DrawScope.bubbles(corner: Offset, side: Float, at: Float) {
    if (at >= 1f) return
    repeat(14) { nth ->
        val risen = (at * 1.5f - nth * 0.035f).coerceIn(0f, 1f)
        if (risen == 0f || risen == 1f) return@repeat
        val drifts = 0.12f * sin(risen * 5f + nth) + (nth % 5 - 2) * 0.07f * risen
        val middle = corner + Offset(0.24f + drifts, 0.2f - 0.5f * risen) * side
        val round = side * (0.018f + 0.012f * (nth % 4)) * (0.6f + risen)
        drawCircle(KidsLight, round, middle, alpha = 0.35f * (1f - risen))
        drawCircle(KidsLight, round, middle, alpha = 1f - risen, style = Stroke(side * 0.006f))
        drawCircle(KidsLight, round * 0.22f, middle - Offset(round, round) * 0.4f, alpha = 1f - risen)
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

private val MUD = listOf(Dot(0.3f, 0.5f), Dot(0.72f, 0.6f), Dot(0.5f, 0.78f), Dot(0.55f, 0.36f), Dot(0.24f, 0.8f))
internal const val KIDS_SHAPE_TAG = "kids-shape-"
internal const val KIDS_BOAT_TAG = "kids-boat-"
internal const val KIDS_MUD_TAG = "kids-mud"
private const val CROSSES_MS = 2_200
private const val ON_THE_BRIDGE = 0.5f
private const val WAVES = 11
