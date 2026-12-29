@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Cake
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Face
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Bones
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsCloth
import com.dewijones92.totum.theme.KidsJumpers
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMoon
import com.dewijones92.totum.theme.KidsMountainNight
import com.dewijones92.totum.theme.KidsPartyGrass
import com.dewijones92.totum.theme.KidsPartySky
import kotlin.math.roundToInt

@Composable
internal fun PartyStop(travels: Travels, look: Look, voice: KidsVoice) {
    val voyage = travels.voyage
    val cake = remember { partyCake(voyage) }
    var out by remember { mutableStateOf(emptySet<Int>()) }
    val dances = out.size >= cake.candles
    val practice = LocalPractice.current
    fun blow(nth: Int) {
        if (nth in out) return
        out = out + nth
        travels.count(out.size, after = Noise.PUFF)
    }
    DisposableEffect(travels) {
        onDispose {
            travels.dances = false
            travels.tells(Happening.MusicEnds)
        }
    }
    LaunchedEffect(dances) {
        travels.dances = dances
        if (dances) practice.done(Act.BLOW)
        if (dances) travels.tells(Happening.Music(Tune.PARTY.beatMs.toLong()))
        if (dances) travels.settles(STANDS_MS)
        travels.say("happy-birthday")
    }
    Evening()
    val done = { travels.finish(voyage.luggage.copy(cake = cake)) }.takeIf { dances }
    val asks = { travels.say("happy-birthday") }.takeUnless { dances }
    StopScreen(travels, look, voice, "happy-birthday", onDone = done, asks = asks) {
        OnABoard { board ->
            val seats = if (board.wide > board.high) SIDEWAYS else UPRIGHT
            Guests(board, seats, travels, look.clock, dances)
            Table(board, seats)
            Candlelight(board, seats, cake, out, Words.written(travels.clip("candle")), ::blow)
        }
    }
    if (dances) Petals()
}

private fun partyCake(voyage: Voyage): Cake {
    val made = voyage.luggage.cake.takeIf(Cake::baked) ?: voyage.lastCake?.copy(candles = 0) ?: Cake(layers = 2)
    return made.copy(candles = made.candles.takeIf { it > 0 } ?: voyage.candles)
}

private class Seat(val at: Dot, val share: Float)

private class Seats(val table: Float, val cake: Float, val birthday: Seat, val driver: Seat, val guests: List<Seat>)

private val SIDEWAYS = Seats(
    table = 0.84f,
    cake = 0.52f,
    birthday = Seat(Dot(0.75f, 0.86f), 0.4f),
    driver = Seat(Dot(0.35f, 0.87f), 0.24f),
    guests = listOf(
        Seat(Dot(0.08f, 0.9f), 0.24f),
        Seat(Dot(0.925f, 0.9f), 0.22f),
        Seat(Dot(0.24f, 0.88f), 0.2f),
        Seat(Dot(0.17f, 0.68f), 0.18f),
    ),
)
private val UPRIGHT = Seats(
    table = 0.84f,
    cake = 0.46f,
    birthday = Seat(Dot(0.84f, 0.86f), 0.32f),
    driver = Seat(Dot(0.28f, 0.86f), 0.23f),
    guests = listOf(
        Seat(Dot(0.13f, 0.88f), 0.24f),
        Seat(Dot(0.13f, 0.68f), 0.22f),
        Seat(Dot(0.86f, 0.68f), 0.2f),
        Seat(Dot(0.33f, 0.66f), 0.17f),
    ),
)

@Composable
private fun Guests(board: Board, seats: Seats, travels: Travels, clock: FloatState, dances: Boolean) {
    val voyage = travels.voyage
    val hasDriver = LocalDriver.current.driver.face != Face.NOBODY
    val others = listOf(GRANDMA, GRANDAD) + voyage.luggage.friends
    val seated = others.zip(seats.guests) + (voyage.birthday to seats.birthday)
    val items = seated.mapIndexed { nth, pair ->
        Triple(pair.second.at.y, nth, Pair<Passenger?, Seat>(pair.first, pair.second))
    } + if (hasDriver) listOf(Triple(seats.driver.at.y, DRIVER_KEY, null to seats.driver)) else emptyList()
    items.sortedBy { it.first }.forEach { (_, nth, sits) ->
        val (guest, seat) = sits
        key(nth) {
            if (guest == null) {
                val side = maxOf(board.share(seat.share), 64.dp)
                DriverAtTheParty(
                    side = side,
                    clock = clock,
                    dances = dances,
                    modifier = Modifier.offset {
                        val foot = board.spot(seat.at)
                        IntOffset(
                            (foot.x - side.toPx() / 2).roundToInt(),
                            (foot.y - side.toPx() * TALL_GUEST).roundToInt(),
                        )
                    }.size(side, side * TALL_GUEST),
                )
            } else {
                Guest(guest, seat, board, travels, clock, dances, nth)
            }
        }
    }
}

@Composable
private fun Guest(
    guest: Passenger,
    seat: Seat,
    board: Board,
    travels: Travels,
    clock: FloatState,
    dances: Boolean,
    nth: Int,
) {
    val side = maxOf(board.share(seat.share), 64.dp)
    if (guest == Voyage.MANGO) return AtTheParty(seat, side, board, travels, clock)
    val jumper = KidsJumpers[nth % KidsJumpers.size].takeIf { guest.drawn !in WHOLE }
    val tall = if (jumper == null) 1f else TALL_GUEST
    Greeting(
        drawn = guest.drawn,
        side = side,
        spoken = Words.written(travels.clip(guest.word)),
        tag = "$KIDS_GUEST_TAG$nth",
        clock = clock,
        onTouch = { travels.say(guest.word) },
        modifier = Modifier.offset {
            val foot = board.spot(seat.at)
            IntOffset((foot.x - side.toPx() / 2).roundToInt(), (foot.y - side.toPx() * tall).roundToInt())
        }.size(side, side * tall),
        seed = nth,
        dances = dances,
        jumper = jumper,
    )
}

@Composable
private fun AtTheParty(seat: Seat, side: Dp, board: Board, travels: Travels, clock: FloatState) {
    val mascot = LocalMango.current ?: return
    val wide = side * (Bones.WIDE / Bones.HIGH)
    val spoken = Words.written(travels.clip("mango"))
    val place = Modifier.offset {
        val foot = board.spot(seat.at)
        IntOffset((foot.x - wide.toPx() * 0.4f).roundToInt(), (foot.y - side.toPx()).roundToInt())
    }.size(wide, side)
    MangoHere(mascot, clock, place, spoken) { travels.say("mango") }
}

@Composable
private fun Evening() {
    val temple = rememberPicture("temple lit")
    val stall = rememberPicture("stall")
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val unit = unitOf(size)
            val ground = size.height * 0.62f
            drawRect(Brush.verticalGradient(KidsPartySky, endY = ground))
            repeat(STARS) { nth ->
                val at = Offset((nth * 73 % 101) / 101f * size.width, (nth * 41 % 97) / 97f * size.height * 0.4f)
                drawCircle(KidsMoon, unit * (0.003f + nth % 3 * 0.0015f), at, alpha = 0.8f)
            }
            peak(Offset(size.width * 0.14f, ground), unit * 0.6f, unit * 0.42f, KidsMountainNight)
            peak(Offset(size.width * 0.88f, ground), unit * 0.62f, unit * 0.46f, KidsMountainNight)
            drawRect(KidsPartyGrass, Offset(0f, ground), Size(size.width, size.height - ground))
            val hill = Size(size.width * 1.2f, unit * 0.2f)
            drawOval(KidsPartyGrass, Offset(-size.width * 0.1f, ground - unit * 0.05f), hill)
            temple?.let { picture(it, Offset(size.width * 0.11f, ground + unit * 0.03f), unit * 0.3f) }
            stall?.let { picture(it, Offset(size.width * 0.9f, ground + unit * 0.05f), unit * 0.26f) }
            val high = size.height * if (size.height > size.width) 0.27f else 0.05f
            listOf(-0.04f, 0.32f, 0.68f, 1.04f).zipWithNext { from, to ->
                val left = Offset(size.width * from, high)
                lanterns(left, Offset(size.width * to, high), unit * 0.12f, 3, unit * 0.055f)
            }
        },
    )
}

@Composable
private fun Table(board: Board, seats: Seats) = Spacer(
    Modifier.fillMaxSize().drawBehind {
        val top = board.high * seats.table
        val deep = board.side * 0.09f
        val cloth = Path().apply {
            moveTo(0f, top)
            lineTo(0f, board.high * 0.97f)
            quadraticTo(center.x, board.high * 1.06f, board.wide, board.high * 0.97f)
            lineTo(board.wide, top)
            close()
        }
        drawPath(cloth, KidsCloth)
        val dots = PathEffect.dashPathEffect(floatArrayOf(1f, board.side * 0.06f))
        drawLine(
            KidsLight,
            Offset(board.side * 0.03f, top + deep),
            Offset(board.wide, top + deep),
            strokeWidth = board.side * 0.018f,
            cap = StrokeCap.Round,
            pathEffect = dots,
        )
        drawOval(KidsLight, Offset(0f, top - deep / 2), Size(board.wide, deep))
    },
)

@Composable
private fun Candlelight(
    board: Board,
    seats: Seats,
    cake: Cake,
    out: Set<Int>,
    spoken: String,
    onBlow: (Int) -> Unit,
) {
    val side = board.share(seats.cake)
    val wide = board.side * seats.cake
    val corner = Offset((board.wide - wide) / 2, board.high * (seats.table + 0.02f) - wide * 0.95f)
    val around = Offset(corner.x, corner.y - wide * 0.47f)
    val flames = remember(board, cake) {
        List(cake.candles) { nth -> flameAt(nth, cake.candles).let { corner + Offset(it.x * wide, it.y * wide) } }
    }
    val blow by rememberUpdatedState(onBlow)
    val gone by rememberUpdatedState(out)
    fun next(): Int? = flames.indices.firstOrNull { it !in gone }
    fun wipe(at: Offset, reach: Float) {
        flames.indices.filter { it !in gone }
            .minByOrNull { (flames[it] - at).getDistance() }
            ?.takeIf { (flames[it] - at).getDistance() < reach }
            ?.let { blow(it) }
    }
    Box(
        Modifier.offset { IntOffset(corner.x.roundToInt(), corner.y.roundToInt()) }.size(side),
    ) { CakeOnAPlate(cake, Modifier.fillMaxSize()) { it !in out } }
    if (out.size >= cake.candles) return
    Spacer(
        Modifier
            .offset { IntOffset(around.x.roundToInt(), around.y.roundToInt()) }
            .size(side)
            .testTag(KIDS_CANDLES_TAG)
            .semantics {
                contentDescription = spoken
                role = Role.Button
                onClick {
                    next()?.let { blow(it) }
                    true
                }
            }
            .pointerInput(flames) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    wipe(around + down.position, TOUCH.toPx())
                    drag(down.id) { wipe(around + it.position, WIPE.toPx()) }
                }
            },
    )
    next()?.let { nth ->
        val at = board.dot(flames[nth])
        val beside = 0.12f * board.side / board.wide
        Helping(
            step = out.size,
            board = board,
            from = Dot(at.x - beside, at.y),
            to = Dot(at.x + beside, at.y),
            act = Act.BLOW,
            around = Ringed(at, board.share(0.18f), stands = false),
        ) { blow(nth) }
    }
}

private val GRANDMA = Passenger.Ours("👵", WordId("grandma"))
private val GRANDAD = Passenger.Ours("👴", WordId("grandad"))
private val WHOLE = setOf("🦆", "🐑")
private val TOUCH = 64.dp
private val WIPE = 16.dp
internal const val KIDS_GUEST_TAG = "kids-guest-"
internal const val KIDS_CANDLES_TAG = "kids-candles"
private const val DRIVER_KEY = -1
private const val STARS = 26
