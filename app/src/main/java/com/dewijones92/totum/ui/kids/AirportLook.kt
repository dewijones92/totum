@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Airport
import com.dewijones92.totum.kids.CaseShape
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMeadowMid
import com.dewijones92.totum.theme.KidsMeadowSky
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsStone
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun AirportStop(travels: Travels, look: Look, voice: KidsVoice, onLoaded: () -> Unit) {
    var airport by remember { mutableStateOf(Airport.of(travels.voyage.ride)) }
    LaunchedEffect(Unit) { travels.say("aeroplane") }
    LaunchedEffect(airport.done) {
        if (!airport.done) return@LaunchedEffect
        delay(STANDS_MS)
        onLoaded()
    }
    fun put(case: CaseShape, hole: CaseShape): Boolean {
        val next = airport.put(case, hole)
        if (next == airport) return false
        airport = next
        travels.count(next.loaded.size, after = Noise.POP)
        return true
    }
    fun putTheCake() {
        airport = airport.putTheCake()
        travels.say("cake", after = Noise.POP)
    }
    Runway()
    StopScreen(travels, look, voice, "aeroplane") {
        OnABoard { board ->
            val plane = board.share(0.62f)
            Drawn("plane", plane, Modifier.standing(board, plane) { Dot(0.5f, 0.56f) })
            Holes(board, airport)
            Cases(board, airport, ::put)
            if (airport.cakeIsNext) TheCakeGoesLast(board, travels, ::putTheCake)
        }
    }
}

private fun Board.row(nth: Int, of: Int, down: Float) = Dot(0.5f + (nth - (of - 1) / 2f) * caseWide(of) / wide, down)

private fun Board.caseWide(of: Int): Float = minOf(wide / of, side * 0.27f)

@Composable
private fun Holes(board: Board, airport: Airport) {
    val many = airport.holes.size
    val wide = board.caseWide(many)
    val foot = board.high * HOLES
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val panel = Size(wide * many + wide * 0.2f, wide * 1.16f)
            val corner = Offset(center.x - panel.width / 2, foot - wide * 1.08f)
            drawRoundRect(KidsLight, corner, panel, CornerRadius(wide * 0.2f))
            airport.holes.forEachIndexed { nth, shape ->
                val at = Offset(center.x + (nth - (many - 1) / 2f) * wide - wide * 0.46f, foot - wide * 0.96f)
                case(shape, at, wide * 0.92f, hole = shape !in airport.loaded)
            }
        },
    )
}

@Composable
private fun Cases(board: Board, airport: Airport, onPut: (CaseShape, CaseShape) -> Boolean) {
    val many = airport.cases.size
    val side = board.share(board.caseWide(many) / board.side)
    val spoken = stringResource(R.string.kids_a_case)
    airport.cases.forEachIndexed { nth, case ->
        if (case in airport.loaded) return@forEachIndexed
        key(case) {
            Carried(
                board = board,
                at = board.row(nth, many, CASES),
                side = side,
                spoken = spoken,
                tag = "$KIDS_CASE_TAG${case.name.lowercase()}",
                onDrop = { there -> there.y < NEAR_THE_HOLES && onPut(case, board.holeAt(there, airport)) },
                onTap = { onPut(case, case) },
            ) {
                Spacer(
                    Modifier.fillMaxSize().drawBehind { case(case, Offset.Zero, size.width * 0.92f, hole = false) },
                )
            }
        }
    }
    airport.asked?.let { asked ->
        val from = board.row(airport.cases.indexOf(asked), many, CASES)
        val to = board.row(airport.holes.indexOf(asked), many, HOLES)
        Helping(airport.loaded.size, board, from, to) { onPut(asked, asked) }
    }
}

private fun Board.holeAt(there: Dot, airport: Airport): CaseShape =
    airport.holes.withIndex().minBy { (nth, _) -> abs(row(nth, airport.holes.size, HOLES).x - there.x) }.value

@Composable
private fun TheCakeGoesLast(board: Board, travels: Travels, onPut: () -> Unit) {
    val side = board.share(0.32f)
    val from = Dot(0.5f, CASES)
    Carried(
        board = board,
        at = from,
        side = side,
        spoken = Words.written(travels.clip("cake")),
        tag = KIDS_CAKE_GOES_TAG,
        onDrop = { there -> (there.y < NEAR_THE_HOLES).also { if (it) onPut() } },
        onTap = onPut,
    ) { CakeOnAPlate(travels.voyage.luggage.cake, Modifier.fillMaxSize()) }
    Helping("cake", board, from, Dot(0.5f, HOLES), onPut)
}

@Composable
private fun Runway() = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawBehind {
        val ground = size.height * 0.5f
        drawRect(Brush.verticalGradient(KidsMeadowSky, endY = ground))
        drawRect(Brush.verticalGradient(KidsMeadowMid, startY = ground), Offset(0f, ground), size)
        val top = size.height * 0.62f
        drawRect(KidsStone[1], Offset(0f, top), size)
        val dash = size.minDimension * 0.12f
        var x = 0f
        while (x < size.width) {
            val at = Offset(x, size.height * 0.8f)
            drawRoundRect(KidsLight, at, Size(dash, dash * 0.14f), CornerRadius(dash * 0.07f))
            x += dash * 1.8f
        }
    },
)

private fun DrawScope.case(shape: CaseShape, corner: Offset, wide: Float, hole: Boolean) {
    val body = shape.outline(Rect(corner + Offset(wide * 0.05f, wide * 0.17f), Size(wide * 0.9f, wide * 0.8f)))
    if (hole) return drawPath(body, KidsShade, alpha = 0.32f)
    val colour: Color = KidsPaints[shape.ordinal]
    val grip = Rect(corner + Offset(wide * 0.36f, wide * 0.04f), Size(wide * 0.28f, wide * 0.3f))
    val line = Stroke(wide * 0.05f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawArc(KidsInk, 180f, 180f, useCenter = false, grip.topLeft, grip.size, style = line)
    drawPath(body, colour, style = Stroke(wide * 0.09f, join = StrokeJoin.Round))
    drawPath(body, colour)
    drawCircle(KidsLight, wide * 0.09f, corner + Offset(wide * 0.5f, wide * 0.62f), alpha = 0.85f)
}

private fun CaseShape.outline(space: Rect): Path = Path().also { path ->
    when (this) {
        CaseShape.ROUND -> path.addOval(Rect(space.center, space.height / 2))
        CaseShape.SQUARE -> path.addRoundRect(RoundRect(space, CornerRadius(space.width * 0.1f)))
        CaseShape.THREE_CORNERED -> path.corners(
            listOf(space.topCenter, space.bottomRight, space.bottomLeft),
        )
        CaseShape.STAR -> path.corners(
            List(10) { nth ->
                val angle = nth * PI.toFloat() / 5 - PI.toFloat() / 2
                val far = space.height * if (nth % 2 == 0) 0.52f else 0.27f
                space.center + Offset(cos(angle) * far, sin(angle) * far)
            },
        )
    }
}

private fun Path.corners(at: List<Offset>) {
    at.forEachIndexed { nth, (x, y) -> if (nth == 0) moveTo(x, y) else lineTo(x, y) }
    close()
}

internal const val KIDS_CASE_TAG = "kids-case-"
internal const val KIDS_CAKE_GOES_TAG = "kids-cake-goes"
private const val HOLES = 0.68f
private const val CASES = 0.99f
private const val NEAR_THE_HOLES = 0.84f
