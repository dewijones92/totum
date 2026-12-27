@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Cake
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Face
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Stop
import com.dewijones92.totum.kids.Topping
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.theme.KidsCounter
import com.dewijones92.totum.theme.KidsKitchen
import com.dewijones92.totum.theme.KidsLanterns
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapGrass
import com.dewijones92.totum.theme.KidsMapIsland
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.theme.KidsMeadowLeaf
import com.dewijones92.totum.theme.KidsMeadowNear
import com.dewijones92.totum.theme.KidsMeadowSky
import com.dewijones92.totum.theme.KidsMeadowTrack
import com.dewijones92.totum.theme.KidsMountain
import com.dewijones92.totum.theme.KidsMountainFar
import com.dewijones92.totum.theme.KidsNightSky
import com.dewijones92.totum.theme.KidsSun
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun VoyageMap(travels: Travels, visit: Visit, look: Look, night: Boolean) =
    OnABoard(Modifier.testTag(KIDS_MAP_TAG)) { board -> TheMap(board, travels, visit, look, night) }

@Composable
private fun TheMap(board: Board, travels: Travels, visit: Visit, look: Look, night: Boolean) {
    val upright = board.high > board.wide
    val map = remember(board) {
        (if (upright) MapPlan.UPRIGHT else MapPlan.SIDEWAYS).on(Size(board.wide, board.high))
    }
    val rolls = remember(map) { Animatable(map.parked(travels.at)) }
    val flies = remember { Animatable(0f) }
    var going by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val wobbles = rememberLively()
    fun enter(stop: Stop?) = if (stop == null) travels.play() else travels.arrive(stop, visit.chosen)
    fun go(stop: Stop?) {
        if (stop != null && !travels.voyage.open(stop)) return wobbles.touch()
        if (going) return enter(stop)
        going = true
        travels.sounds(Noise.TOOT)
        scope.launch {
            rolls.animateTo(map.parked(stop), tween(ROLLS_MS))
            if (stop == Stop.PARTY) flies.animateTo(1f, tween(FLIES_MS))
            enter(stop)
        }
    }
    Ground(map, night)
    map.places().forEach { stop ->
        key(stop) { OnTheMap(stop, map, travels, look.clock, wobbles) { go(stop) } }
    }
    Engine(map, look.clock) { rolls.value }
    if (going) Flying(map) { flies.value }
    TheBoxOnTheMap(travels, look)
    if (visit.languages.size > 1) FlagsOnTheMap(visit, look, upright)
    val next = travels.voyage.train
    val at = map.middle(next).let { Dot(it.x / board.wide, it.y / board.high) }
    if (!going) Helping(next, board, Dot(at.x, at.y + 0.2f), Dot(at.x, at.y + 0.04f), help = null)
}

@Composable
private fun TheBoxOnTheMap(travels: Travels, look: Look) =
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        val (away, side) = if (look.room.low) 8.dp to 64.dp else EDGE to CORNER
        ToTheBox(travels, Modifier.align(Alignment.TopEnd).padding(away).size(side))
    }

@Composable
private fun FlagsOnTheMap(visit: Visit, look: Look, upright: Boolean) =
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        val across = if (upright) visit.languages.size + 1 else 2
        val place = if (upright) Alignment.BottomCenter else Alignment.BottomEnd
        val (beside, below) = if (look.room.low) BESIDE_THE_PADLOCK to 0.dp else EDGE to EDGE
        Box(Modifier.align(place).padding(start = EDGE, end = beside, bottom = below)) { FlagRope(visit, look, across) }
    }

private fun MapPlan.MapOn.places(): List<Stop?> = listOf(null) + Stop.entries

@Composable
private fun Ground(map: MapPlan.MapOn, night: Boolean) {
    val castle = rememberPicture("castle")
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val unit = map.unit
            drawRect(KidsMapGrass)
            drawPath(map.sea, KidsMapSand, style = Stroke(52f * unit))
            drawPath(map.sea, KidsMapSea)
            drawPath(map.island, KidsMapSand, style = Stroke(40f * unit))
            drawPath(map.island, KidsMapIsland)
            map.peaks.forEachIndexed { nth, foot ->
                val colours = if (nth == map.peaks.lastIndex) KidsMountain else KidsMountainFar
                peak(foot, (150f + 20f * nth) * unit, (150f + 25f * nth) * unit, colours)
            }
            map.trees.forEach { tree(it, 105f * unit, KidsMeadowLeaf) }
            castle?.let { picture(it, map.castle, 190f * unit) }
            drawPath(map.track, KidsMeadowTrack, style = Stroke(30f * unit, cap = StrokeCap.Round))
            val sleepers = PathEffect.dashPathEffect(floatArrayOf(7f * unit, 13f * unit))
            drawPath(map.track, KidsMapSand, style = Stroke(16f * unit, pathEffect = sleepers))
            val dots = PathEffect.dashPathEffect(floatArrayOf(4f * unit, 24f * unit))
            drawPath(map.flight, KidsLight, style = Stroke(10f * unit, cap = StrokeCap.Round, pathEffect = dots))
            if (night) drawRect(KidsNightSky.first(), alpha = 0.5f)
        },
    )
}

@Composable
private fun Engine(map: MapPlan.MapOn, clock: FloatState, along: () -> Float) {
    val engine = rememberPicture("🚂")
    val crew = rememberCrew()
    val rewards = LocalRewards.current
    val mascot = LocalMango.current
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val foot = map.engine(along()) + Offset(0f, 14f * map.unit)
            val right = map.goesRight(along())
            clock.floatValue
            val behind = foot + Offset(if (right) -62f else 62f, -14f) * map.unit
            standing(behind, 150f * map.unit, facesLeft = !right) { mascot?.draw(this, tiny = true) }
            val side = 104f * map.unit
            scale(if (right) -1f else 1f, 1f, foot) { engine?.let { picture(it, foot, side) } }
            val cab = foot + Offset(if (right) -side * 0.247f else side * 0.247f, -side * 0.64f)
            drawDriverFace(crew, cab, side * 0.23f, golden = rewards.isNotEmpty())
        },
    )
}

@Composable
private fun Flying(map: MapPlan.MapOn, along: () -> Float) {
    val plane = rememberPicture("plane")
    val crew = rememberCrew()
    val rewards = LocalRewards.current
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            if (along() == 0f) return@drawBehind
            val foot = map.plane(along()) + Offset(0f, 60f * map.unit)
            val side = 130f * map.unit
            plane?.let { picture(it, foot, side) }
            val cabin = foot + Offset(side * 0.12f, -side * 0.52f)
            drawDriverFace(crew, cabin, side * 0.14f, golden = rewards.isNotEmpty())
        },
    )
}

@Composable
private fun OnTheMap(
    stop: Stop?,
    map: MapPlan.MapOn,
    travels: Travels,
    clock: FloatState,
    wobbles: Lively,
    onTouch: () -> Unit,
) {
    val voyage = travels.voyage
    val next = stop == voyage.train
    val open = stop == null || voyage.open(stop)
    val middle = map.middle(stop)
    val side = with(LocalDensity.current) { (map.round * 2).toDp() }
    val spoken = stringResource(stop.title)
    Box(
        Modifier
            .offset { IntOffset((middle.x - map.round).roundToInt(), (middle.y - map.round).roundToInt()) }
            .size(side)
            .testTag("$KIDS_STOP_TAG${stop?.name?.lowercase() ?: "games"}")
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onTouch() }
            .graphicsLayer {
                val breath = if (next) sin(clock.floatValue * 2.4f) * 0.03f else 0f
                val asked = if (next) (1f - wobbles.at) * sin(wobbles.at * 20f) * 0.12f else 0f
                scaleX = 1f + breath + asked
                scaleY = scaleX
            }
            .drawBehind { if (next) drawCircle(KidsSun, size.width * 0.58f, alpha = 0.75f) },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .shadow(side * 0.04f, CircleShape)
                .clip(CircleShape)
                .drawWithContent {
                    worldOf(stop)
                    drawContent()
                    if (!open) drawRect(KidsLight, alpha = 0.5f)
                },
        ) { Inside(stop, side, voyage) }
        Spacer(Modifier.fillMaxSize().border(side * 0.045f, KidsLight, CircleShape))
        if (stop != null && stop in voyage.stickers) Sticker(stop, side, voyage.lastCake)
    }
}

@Composable
private fun BoxScope.Sticker(stop: Stop, side: Dp, cake: Cake?) {
    val place = Modifier.align(BiasAlignment(1.2f, -1.2f))
    if (stop == Stop.PARTY && cake != null) {
        Box(place.size(side * 0.42f).background(KidsLight, CircleShape).padding(side * 0.05f)) {
            CakeOnAPlate(cake, Modifier.fillMaxSize())
        }
    } else {
        Drawn("⭐", side * 0.34f, place)
    }
}

private fun DrawScope.worldOf(stop: Stop?) {
    val (sky, ground) = when (stop) {
        Stop.BAKERY -> KidsKitchen.last() to KidsCounter.first()
        Stop.PARTY -> KidsMapSand to KidsLanterns[1]
        Stop.FLIGHT -> KidsMeadowSky[1] to KidsMapSea
        null, Stop.PATCH -> KidsMeadowSky[1] to KidsMeadowNear.first()
    }
    drawRect(sky)
    drawOval(ground, Offset(-size.width * 0.15f, size.height * 0.64f), Size(size.width * 1.3f, size.height * 0.75f))
}

@Composable
private fun BoxScope.Inside(stop: Stop?, side: Dp, voyage: Voyage) {
    val cake = voyage.luggage.cake.takeIf(Cake::baked) ?: voyage.lastCake ?: SAMPLE
    when (stop) {
        null -> {
            Drawn("🎈", side * 0.32f, Modifier.align(BiasAlignment(0.45f, -0.65f)))
            Drawn("🐮", side * 0.42f, Modifier.align(BiasAlignment(-0.6f, 0.4f)))
            Drawn("🦆", side * 0.36f, Modifier.align(BiasAlignment(0.5f, 0.55f)))
        }
        Stop.PATCH -> {
            Drawn("barn", side * 0.56f, Modifier.align(BiasAlignment(-0.1f, -0.45f)))
            Drawn("🚜", side * 0.42f, Modifier.align(BiasAlignment(-0.7f, 0.5f)))
            Drawn("pumpkin", side * 0.36f, Modifier.align(BiasAlignment(0.6f, 0.55f)))
        }
        Stop.BAKERY -> CakeOnAPlate(cake, Modifier.size(side * 0.72f).align(BiasAlignment(0f, 0.2f)))
        Stop.FLIGHT -> {
            Drawn("plane", side * 0.84f, Modifier.align(Alignment.Center))
            if (LocalDriver.current.driver.face != Face.NOBODY) {
                FaceInARing(side * 0.28f, Modifier.align(BiasAlignment(0.32f, -0.1f)))
            }
        }
        Stop.PARTY -> {
            Drawn("🎈", side * 0.32f, Modifier.align(BiasAlignment(-0.7f, -0.45f)))
            Drawn("temple", side * 0.6f, Modifier.align(BiasAlignment(0f, 0.3f)))
            Drawn("🎁", side * 0.28f, Modifier.align(BiasAlignment(0.65f, 0.6f)))
        }
    }
}

internal val Stop?.title: Int
    get() = when (this) {
        null -> R.string.kids_map_games
        Stop.PATCH -> R.string.kids_map_patch
        Stop.BAKERY -> R.string.kids_map_bakery
        Stop.FLIGHT -> R.string.kids_map_flight
        Stop.PARTY -> R.string.kids_map_party
    }

internal const val KIDS_MAP_TAG = "kids-map"
internal const val KIDS_STOP_TAG = "kids-stop-"
private val BESIDE_THE_PADLOCK = 76.dp
private const val ROLLS_MS = 1_400
private const val FLIES_MS = 1_200
private val SAMPLE = Cake(
    layers = 2,
    toppings = listOf(Dot(0.36f, 0.3f), Dot(0.64f, 0.3f), Dot(0.5f, 0.62f)).map { Topping("🍓", it) },
    candles = 3,
)
