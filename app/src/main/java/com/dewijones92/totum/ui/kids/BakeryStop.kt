@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Baking
import com.dewijones92.totum.kids.BakingStep
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Goal
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Luggage
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Stirring
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsBatter
import com.dewijones92.totum.theme.KidsCounter
import com.dewijones92.totum.theme.KidsKitchen
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSpoon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun BakeryStop(travels: Travels, look: Look, voice: KidsVoice) {
    var baking by remember { mutableStateOf(Baking.of(travels.voyage)) }
    val friends = travels.voyage.luggage.friends
    val asked = baking.step.asked
    val practice = LocalPractice.current
    fun now(next: Baking) {
        if (baking.stepDoneBy(next)) practice.done(baking.step.act)
        baking = next
        if (next.cake.baked) travels.keep(Luggage(friends, next.cake))
    }
    var rings: Noise? by remember { mutableStateOf(null) }
    LaunchedEffect(baking.step) {
        val word = asked ?: return@LaunchedEffect
        travels.settles()
        travels.say(word, after = rings)
        rings = null
    }
    LaunchedEffect(baking.finished) {
        if (!baking.finished) return@LaunchedEffect
        travels.settles(STANDS_MS * 2)
        travels.finish(Luggage(friends, baking.cake))
    }
    Kitchen()
    val decorated = { now(baking.decorated()) }.takeIf { baking.step.free }
    StopScreen(travels, look, voice, asked.takeUnless { baking.step.free }, onDone = decorated) {
        OnABoard { board ->
            when (baking.step) {
                BakingStep.EGGS -> Eggs(board, baking) { egg ->
                    if (egg in baking.cracked) return@Eggs
                    now(baking.crack(egg))
                    travels.count(baking.cracked.size, after = Noise.CRACK)
                    travels.tells(Happening.InPlace)
                }
                BakingStep.STIR -> Bowl(
                    board = board,
                    baking = baking,
                    onStir = { at, middle -> now(baking.stir(at, middle)) },
                    onLift = { now(baking.copy(stirring = baking.stirring.lifted())) },
                )
                BakingStep.OVEN -> Oven(board, baking) {
                    rings = Noise.BELL
                    now(baking.bake(LAYERS))
                }
                BakingStep.ICING -> Icing(board, baking.cake, travels) { now(baking.copy(cake = it)) }
                BakingStep.FRUIT -> Fruit(board, baking.cake, travels) { now(baking.copy(cake = it)) }
                BakingStep.CANDLES -> Candles(board, baking, travels) { which ->
                    if (which in baking.onTheCake) return@Candles
                    now(baking.candle(which))
                    travels.count(baking.cake.candles)
                    travels.tells(Happening.InPlace)
                }
            }
        }
    }
}

private fun Baking.stepDoneBy(next: Baking) = next.step != step || next.finished

private val BakingStep.act: Act
    get() = when (this) {
        BakingStep.EGGS -> Act.EGGS
        BakingStep.STIR -> Act.STIR
        BakingStep.OVEN -> Act.OVEN
        BakingStep.ICING -> Act.ICING
        BakingStep.FRUIT -> Act.FRUIT
        BakingStep.CANDLES -> Act.CANDLES
    }

private val BakingStep.asked: String?
    get() = when (this) {
        BakingStep.EGGS -> "egg"
        BakingStep.OVEN, BakingStep.ICING -> "cake"
        BakingStep.CANDLES -> "candle"
        BakingStep.STIR, BakingStep.FRUIT -> null
    }

@Composable
private fun Kitchen() = Box(Modifier.fillMaxSize()) {
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            drawRect(KidsKitchen[0])
            val wide = size.minDimension * 0.1f
            var x = 0f
            while (x < size.width) {
                drawRect(KidsKitchen[1], Offset(x, 0f), Size(wide, size.height))
                x += wide * 2
            }
            val top = size.height * COUNTER
            drawRect(KidsCounter[1], Offset(0f, top), Size(size.width, size.height - top))
            drawRect(KidsCounter[0], Offset(0f, top), Size(size.width, size.height * 0.03f))
        },
    )
    DriverInWindow(
        side = 60.dp,
        tag = KIDS_BAKERY_DRIVER_TAG,
        modifier = Modifier.align(BiasAlignment(0.64f, -0.44f)),
    )
}

@Composable
private fun Eggs(board: Board, baking: Baking, onCrack: (Int) -> Unit) {
    val egg = stringResource(R.string.kids_an_egg)
    val side = maxOf(board.share(0.24f), 64.dp)
    MixtureInTheMiddle(board, baking, turned = 0f)
    repeat(Baking.MOST_EGGS) { nth ->
        val at = eggAt(nth, down = 0.98f)
        if (nth in baking.cracked) {
            Drawn("shell", side, Modifier.standing(board, side) { at })
        } else {
            Carried(
                board = board,
                at = at,
                side = side,
                spoken = egg,
                tag = "$KIDS_EGG_TAG$nth",
                lands = above(0.75f, Dot(0.5f, 0.52f)) { onCrack(nth) },
                onTap = { onCrack(nth) },
            ) { Drawn("🥚", side) }
        }
    }
    val next = (0 until Baking.MOST_EGGS).firstOrNull { it !in baking.cracked } ?: return
    val middle = board.middleOf(eggAt(next, down = 0.98f), 0.24f)
    val around = Ringed(eggAt(next, down = 0.98f), side, thing = "$KIDS_EGG_TAG$next")
    Helping(baking.cracked, board, middle, Dot(0.5f, 0.52f), Act.EGGS, around) { onCrack(next) }
}

private fun eggAt(nth: Int, down: Float) = Dot(0.5f + (nth - (Baking.MOST_EGGS - 1) / 2f) * 0.28f, down)

@Composable
private fun MixtureInTheMiddle(board: Board, baking: Baking, turned: Float) {
    val side = board.share(BOWL)
    Mixture(side, baking, turned, Modifier.standing(board, side) { MIDDLE })
}

@Composable
private fun Mixture(side: Dp, baking: Baking, turned: Float, modifier: Modifier = Modifier) {
    val orange = (baking.stirring.turns / Stirring.ENOUGH).coerceIn(0f, 1f)
    Box(modifier.size(side)) {
        Drawn("bowl", side)
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val middle = Offset(size.width * 0.5f, size.height * 0.31f)
                val round = Size(size.width * 0.8f, size.height * 0.2f)
                val corner = middle - Offset(round.width / 2, round.height / 2)
                if (baking.cracked.isNotEmpty()) drawOval(lerp(KidsBatter[0], KidsBatter[1], orange), corner, round)
                if (baking.step == BakingStep.STIR) {
                    val tip = middle + Offset(cos(turned) * round.width * 0.32f, sin(turned) * round.height * 0.3f)
                    val shine = corner + Offset(round.width * 0.2f, round.height * 0.3f)
                    val handle = tip + Offset(size.width * 0.12f, -size.height * 0.4f)
                    drawOval(KidsLight, shine, round * 0.6f, alpha = 0.35f)
                    drawLine(KidsSpoon, tip, handle, size.width * 0.05f, StrokeCap.Round)
                }
            },
        )
    }
}

@Composable
private fun Bowl(board: Board, baking: Baking, onStir: (Dot, Dot) -> Unit, onLift: () -> Unit) {
    var turned by remember { mutableFloatStateOf(0f) }
    val middle = board.spot(MIDDLE) - Offset(0f, board.side * BOWL * 0.69f)
    val scope = rememberCoroutineScope()
    fun stir(at: Offset) {
        turned = atan2(at.y - middle.y, at.x - middle.x)
        onStir(Dot(at.x, at.y), Dot(middle.x, middle.y))
    }
    fun stirTo(turns: Float) {
        val angle = turns * 2 * PI.toFloat()
        stir(middle + Offset(cos(angle), sin(angle)) * board.side * 0.2f)
    }
    var stirs by remember { mutableStateOf(false) }
    fun stirItAll() {
        if (stirs) return
        stirs = true
        scope.launch {
            var stirred = 0f
            stirTo(stirred)
            Animatable(0f).animateTo(Stirring.ENOUGH + 0.1f, tween(STIRS_MS, easing = LinearEasing)) {
                while (stirred < value) {
                    stirred = minOf(stirred + A_BIT_OF_A_TURN, value)
                    stirTo(stirred)
                }
            }
        }
    }
    val spoken = stringResource(R.string.kids_stir)
    Box(
        Modifier.fillMaxSize().testTag(KIDS_BOWL_TAG).spokenButton(spoken) { stirItAll() }.pointerInput(board) {
            awaitEachGesture {
                val down = awaitFirstDown()
                stir(down.position)
                drag(down.id) { stir(it.position) }
                onLift()
            }
        },
    ) {
        MixtureInTheMiddle(board, baking, turned)
        val rim = board.dot(middle)
        val across = 0.24f * board.side / board.wide
        Helping(
            step = baking.step,
            board = board,
            from = Dot(rim.x - across, rim.y),
            to = Dot(rim.x + across, rim.y),
            act = Act.STIR,
            around = Ringed(rim, board.share(BOWL * 0.8f), board.share(BOWL * 0.24f), stands = false),
        ) { stirItAll() }
    }
}

@Composable
private fun Oven(board: Board, baking: Baking, onBaked: () -> Unit) {
    var inside by remember { mutableStateOf(false) }
    val baked by rememberUpdatedState(onBaked)
    LaunchedEffect(inside) {
        if (!inside) return@LaunchedEffect
        delay(BAKES_MS)
        baked()
    }
    val side = board.share(0.62f)
    Drawn(if (inside) "oven hot" else "oven", side, Modifier.standing(board, side) { OVEN })
    if (inside) return
    val tray = board.share(0.4f)
    Carried(
        board = board,
        at = TRAY,
        side = tray,
        spoken = stringResource(R.string.kids_into_the_oven),
        tag = KIDS_TRAY_TAG,
        lands = Landing(
            goals = listOf(Goal(board.middleOf(OVEN, 0.5f))),
            reach = 0f,
            holds = { foot -> 0.takeIf { foot.x > 0.42f } },
        ) { _, _ ->
            inside = true
            true
        },
        onTap = { inside = true },
    ) { Mixture(tray, baking, turned = 0f) }
    Helping(
        step = inside,
        board = board,
        from = board.middleOf(TRAY, 0.4f),
        to = board.middleOf(OVEN, 0.5f),
        act = Act.OVEN,
        around = Ringed(TRAY, tray, thing = KIDS_TRAY_TAG),
    ) { inside = true }
}

internal const val COUNTER = 0.62f
internal const val KIDS_EGG_TAG = "kids-egg-"
internal const val KIDS_BOWL_TAG = "kids-bowl"
internal const val KIDS_TRAY_TAG = "kids-tray"
private const val LAYERS = 2
private const val BOWL = 0.62f
private const val BAKES_MS = 2_600L
private const val STIRS_MS = 5_000
private const val A_BIT_OF_A_TURN = 0.1f
private val MIDDLE = Dot(0.5f, 0.72f)
private val OVEN = Dot(0.72f, 0.86f)
private val TRAY = Dot(0.22f, 0.9f)
