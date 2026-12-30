@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Harbour
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTunnel
import com.dewijones92.totum.theme.KidsWagons
import kotlin.math.roundToInt
import kotlin.random.Random

@Composable
internal fun TowerStop(travels: Travels, look: Look) {
    var tower by remember { mutableStateOf(Harbour.tower(travels.size, Random)) }
    WholeStop(travels, look, "castle", tower.done, ground = { GroundAt(Place.SEASIDE, look, sand = true) }) { board ->
        val bench = remember(board) { Bench(board, tower.pieces.size, low = true) }
        val walls = remember(board) { WallsIn(board, bench, tower.pieces.size) }
        (tower.pieces.indices - tower.placed).forEach { nth ->
            Planned(nth, walls.wide(nth), walls.tall, walls.corner(nth), Modifier.testTag("$KIDS_PLAN_TAG$nth"))
        }
        tower.placed.forEach { nth ->
            Block(nth, walls.wide(nth), walls.tall, walls.corner(nth), Modifier.testTag("$KIDS_WALL_TAG$nth"))
        }
        if (tower.done) tower.placed.forEach { nth -> key(nth) { LooksOut(nth, walls) } }
        if (tower.done) {
            val side = board.share(walls.flag)
            Hopping("🚩", side, now = true, look, Modifier.standing(board, side) { walls.top(tower.pieces.size) })
        }
        val puzzle = PuzzleLook(
            act = Act.STACK,
            tag = KIDS_BLOCK_TAG,
            word = { Words.numbers[it].id.value },
            goes = { walls.middle(tower.placed.size) },
            reach = 0f,
            holds = { foot -> 0.takeIf { board.spot(foot).x < walls.right } },
            asksOn = false,
            atLast = listOf("castle", "flag"),
        )
        Puzzling(board, bench, tower, puzzle, travels, { tower = it }) { nth, _ ->
            Block(nth, walls.wide(nth), walls.tall, corner = null, Modifier.testTag("$KIDS_LOOSE_TAG$nth"))
        }
    }
}

private class WallsIn(private val board: Board, bench: Bench, private val many: Int) {
    private val middle = bench.room.center.x
    private val foot = board.high * Bench.FLOOR
    val tall = bench.piece.height
    val flag: Float = minOf(0.2f, (foot - tall * many) / board.side)
    private val widest = bench.piece.width
    val right = middle + widest / 2

    fun wide(nth: Int): Float = widest * (1f - 0.62f * nth / (many - 1))

    fun corner(nth: Int) = Offset(middle - wide(nth) / 2, foot - tall * (nth + 1))

    fun middle(nth: Int): Dot = board.dot(corner(nth) + Offset(wide(nth), tall) / 2f)

    fun top(done: Int): Dot = board.dot(Offset(middle, foot - tall * done))
}

@Composable
private fun LooksOut(nth: Int, walls: WallsIn) {
    var home by remember { mutableStateOf(false) }
    val peeks by animateFloatAsState(if (home) 1f else 0f, label = "they look out")
    val friends = List(nth + 1) { rememberPicture(LIVES_IN_THE_CASTLE[(it + nth) % LIVES_IN_THE_CASTLE.size]) }
    val corner = walls.corner(nth)
    val place = Modifier.offset { IntOffset(corner.x.roundToInt(), corner.y.roundToInt()) }
    val touched = Modifier.toy(Words.numbers[nth].id.value, Noise.CHIME) { home = !home }
    Spacer(
        place.sized(walls.wide(nth), walls.tall).then(touched).drawWithCache {
            val windows = windowsIn(size.width, size.height, many = nth + 1)
            val panes = windowsOf(nth)
            onDrawBehind {
                if (peeks == 0f) return@onDrawBehind
                drawPath(panes, KidsSun, alpha = peeks)
                windows.zip(friends).forEach { (window, friend) ->
                    val side = window.width * 1.15f
                    val foot = Offset(window.center.x, window.bottom + side * (1f - peeks))
                    clipRect(window.left, window.top, window.right, window.bottom) {
                        friend?.let { picture(it, foot, side) }
                    }
                }
            }
        },
    )
}

@Composable
private fun Block(nth: Int, wide: Float, tall: Float, corner: Offset?, modifier: Modifier) {
    val placed = corner?.let { Modifier.offset { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } } ?: Modifier
    Spacer(
        placed.sized(wide, tall).then(modifier).drawWithCache {
            val windows = windowsOf(nth)
            onDrawBehind { wall(nth, windows) }
        },
    )
}

@Composable
private fun Planned(nth: Int, wide: Float, tall: Float, corner: Offset, modifier: Modifier) = Spacer(
    Modifier.offset { IntOffset(corner.x.roundToInt(), corner.y.roundToInt()) }
        .sized(wide, tall)
        .then(modifier)
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithCache {
            val thick = size.height * OUTLINE
            val shape = battlements(Size(size.width - thick, size.height - thick))
            val windows = windowsOf(nth)
            val dashes = PathEffect.dashPathEffect(floatArrayOf(thick * 2.4f, thick * 1.6f))
            onDrawBehind {
                translate(thick / 2, thick / 2) {
                    drawPath(shape, KidsLight, alpha = 0.35f)
                    drawPath(shape, KidsLight, style = Stroke(thick))
                    drawPath(shape, KidsInk, style = Stroke(thick * 0.6f, pathEffect = dashes))
                }
                drawPath(windows, KidsTunnel, alpha = 0.75f)
            }
        },
)

@Composable
private fun Modifier.sized(wide: Float, tall: Float): Modifier =
    with(LocalDensity.current) { size(wide.toDp(), tall.toDp()) }

private fun battlements(size: Size) = Path().apply {
    val step = size.width / 5
    val tooth = size.height * TOOTH
    moveTo(0f, size.height)
    repeat(3) { nth ->
        lineTo(step * 2 * nth, 0f)
        lineTo(step * (2 * nth + 1), 0f)
        if (nth == 2) return@repeat
        lineTo(step * (2 * nth + 1), tooth)
        lineTo(step * (2 * nth + 2), tooth)
    }
    lineTo(size.width, size.height)
    close()
}

internal fun windowsIn(wide: Float, tall: Float, many: Int): List<Rect> {
    val rows = if (many > 3) listOf(many - many / 2, many / 2) else listOf(many)
    val storey = tall * (1f - BODY - OUTLINE) / rows.size
    val slot = wide / (rows.first() + 0.5f)
    val across = minOf(tall * 0.26f, slot * 0.6f)
    val high = minOf(tall * 0.42f, storey * 0.66f)
    return rows.flatMapIndexed { row, inRow ->
        List(inRow) { nth ->
            val middle = Offset(wide / 2 + (nth - (inRow - 1) / 2f) * slot, tall * BODY + storey * (row + 0.5f))
            Rect(middle - Offset(across, high) / 2f, Size(across, high))
        }
    }
}

private fun CacheDrawScope.windowsOf(nth: Int) = Path().apply {
    windowsIn(size.width, size.height, many = nth + 1).forEach {
        addRoundRect(RoundRect(it, CornerRadius(it.width / 2)))
    }
}

private fun DrawScope.wall(nth: Int, windows: Path) {
    val colours = KidsWagons[nth % KidsWagons.size]
    val tooth = size.height * TOOTH
    val body = Size(size.width, size.height - tooth)
    drawRect(Brush.verticalGradient(colours), Offset(0f, tooth), body)
    val step = size.width / 5
    repeat(3) { drawRect(colours.first(), Offset(step * 2 * it, 0f), Size(step, tooth * 1.1f)) }
    drawPath(windows, KidsTunnel, alpha = 0.75f)
    drawRect(KidsLight, Offset(0f, tooth), Size(size.width, size.height * 0.05f), alpha = 0.5f)
}

private val LIVES_IN_THE_CASTLE = listOf("🐱", "🐰", "🐻", "🦊", "🐸", "🐑")
internal const val KIDS_BLOCK_TAG = "kids-block-"
internal const val KIDS_LOOSE_TAG = "kids-loose-"
internal const val KIDS_WALL_TAG = "kids-wall-"
internal const val KIDS_PLAN_TAG = "kids-plan-"
private const val TOOTH = 0.2f
private const val BODY = 0.25f
internal const val OUTLINE = 0.07f
