@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Drive
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.Met
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.OnTheWay
import com.dewijones92.totum.kids.Ride
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import kotlinx.coroutines.flow.first

internal class Driving(val ride: Ride, private val moves: Boolean) {
    var now by mutableStateOf(Drive(ride))
        private set
    var pushed by mutableStateOf(false)
        private set
    val met by derivedStateOf { now.met }
    val stands by derivedStateOf { now.stands }
    val waits by derivedStateOf { now.waits }
    val arrived by derivedStateOf { now.arrived }
    val leg by derivedStateOf { if (moves) 0 else now.met * 2 + if (now.at > 0f) 1 else 0 }

    fun touched() {
        now = if (moves) now.touched() else now.leapt()
    }

    fun calledOn() {
        now = if (moves) now.calledOn() else now.leapt()
    }

    fun byTheChild(practice: Practice) {
        if (stands) practice.done(Act.TOOT) else if (!pushed) practice.done(Act.ROLL)
        pushed = true
    }

    suspend fun rolls(isHeld: () -> Boolean) {
        if (!moves) return
        var last = withFrameNanos { it }
        while (!now.arrived) {
            if (now.waits && !isHeld()) {
                snapshotFlow { now.waits && !isHeld() }.first { !it }
                last = withFrameNanos { it }
            }
            withFrameNanos { frame ->
                now = now.after(((frame - last) / NANOS).coerceAtMost(LONGEST_STEP), isHeld())
                last = frame
            }
        }
    }

    private companion object {
        const val NANOS = 1_000_000_000f
        const val LONGEST_STEP = 0.1f
    }
}

@Composable
internal fun RideScreen(ride: Ride, travels: Travels, look: Look, night: Boolean) {
    val moves = rememberAnimatorScale() > 0f
    val driving = remember(ride, moves) { Driving(ride, moves) }
    val spoken = stringResource(R.string.kids_ride)
    Rolls(driving)
    TellsOfTheWay(driving, travels)
    Arrives(driving, travels)
    OnABoard(
        Modifier.testTag(KIDS_RIDE_TAG).spokenButton(spoken) { driving.calledOn() },
    ) { board ->
        val lift = liftOf(board, look.room)
        val track = remember(board, driving, lift) { Track(board, driving, lift) }
        TheWay(track, travels, look, night)
        ShowsHowToDrive(track, moves)
    }
    val here = driving.ride.meets.getOrNull(driving.met).takeIf { driving.stands }
    val asked = here?.saysAtFirst ?: driving.lastNamed ?: "train"
    CompositionLocalProvider(LocalMangoIsElsewhere provides true) {
        val asks: (() -> Unit)? = { travels.say(asked) }
        StopScreen(travels, look, travels.voice, asked, asks = asks.takeIf { driving.waits }) {}
    }
    StraightThere(ride, travels, look)
}

@Composable
private fun liftOf(board: Board, room: Room): Float = with(LocalDensity.current) {
    val teller = (room.teller + EDGE * 1.5f).toPx() + WindowInsets.safeDrawing.getBottom(this)
    maxOf(board.high * 0.2f, teller)
}

private val Driving.lastNamed: String?
    get() = ride.meets.getOrNull(met - 1)?.takeUnless { it.what == OnTheWay.TUNNEL }?.who?.word?.value

private val OnTheWay.noise: Noise
    get() = when (this) {
        OnTheWay.SLEEPER, OnTheWay.TUNNEL -> Noise.TOOT
        OnTheWay.HALT -> Noise.POP
        OnTheWay.WATER, OnTheWay.PUDDLE -> Noise.SPLASH
        OnTheWay.FLOCK -> Noise.PUFF
    }

private val Met.saysAtFirst: String
    get() = if (what == OnTheWay.HALT) Words.greeting.id.value else who.word.value

@Composable
private fun Rolls(driving: Driving) {
    val company = LocalCompany.current
    val practice = LocalPractice.current
    val before = remember(driving) { company.touches }
    LaunchedEffect(driving) { driving.rolls { company.held } }
    LaunchedEffect(driving, company.touches) {
        if (company.touches == before) return@LaunchedEffect
        driving.byTheChild(practice)
        driving.touched()
    }
}

@Composable
private fun TellsOfTheWay(driving: Driving, travels: Travels) {
    LaunchedEffect(driving) { travels.say("train", after = Noise.TOOT) }
    val stands = driving.stands
    LaunchedEffect(driving, stands) {
        if (!stands) return@LaunchedEffect
        travels.settles()
        driving.now.next?.let { travels.say(it.saysAtFirst) }
    }
    val met = driving.met
    LaunchedEffect(driving, met) {
        val passed = driving.ride.meets.getOrNull(met - 1) ?: return@LaunchedEffect
        travels.sounds(passed.what.noise)
        travels.tells(Happening.InPlace)
        if (passed.what == OnTheWay.TUNNEL || passed.what == OnTheWay.SLEEPER) return@LaunchedEffect
        travels.settles()
        travels.say(passed.who.word.value)
    }
}

@Composable
private fun Arrives(driving: Driving, travels: Travels) {
    val company = LocalCompany.current
    val arrived = driving.arrived
    LaunchedEffect(driving, arrived) {
        if (!arrived) return@LaunchedEffect
        travels.sounds(Noise.TOOT)
        travels.settles(LOOKS_AT_THE_SIGN_MS)
        if (company.stays) return@LaunchedEffect travels.arrive(driving.ride.to, travels.language)
        Diag.log(KidsCorner.TAG, "the ride is over and so is the visit; the place waits for the next one")
        travels.toTheMap()
    }
}

@Composable
private fun ShowsHowToDrive(track: Track, moves: Boolean) {
    val driving = track.driving
    val board = track.board
    val met = driving.ride.meets.getOrNull(driving.met)
    if (driving.waits && met != null) {
        val at = board.dot(track.whereItWaits(met))
        val side = board.share(track.unit * 0.9f / board.side)
        val middle = board.middleOf(at, track.unit * 0.8f / board.side)
        Helping(met, board, middle, middle, Act.TOOT, Ringed(at, side)) { driving.calledOn() }
    } else if (!driving.stands && !driving.arrived) {
        val engine = board.dot(track.engine)
        val side = board.share(track.unit * 1.3f / board.side)
        val middle = board.middleOf(engine, track.unit * 1.2f / board.side)
        val help = { driving.calledOn() }.takeUnless { moves }
        val ready = !moves || !driving.pushed
        Helping(driving.leg, board, middle, middle, Act.ROLL, Ringed(engine, side), ready = ready, help = help)
    }
}

@Composable
private fun StraightThere(ride: Ride, travels: Travels, look: Look) =
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        val spoken = stringResource(R.string.kids_ride_straight, stringResource(ride.to.look.title))
        val beside = if (look.room.wide) EDGE to CORNER + EDGE * 2 else CORNER + EDGE to EDGE
        RoundPlace(
            ride.to,
            travels.voyage,
            SMALL_PLACE,
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = beside.first, end = beside.second)
                .testTag(KIDS_STRAIGHT_THERE_TAG)
                .semantics { contentDescription = spoken }
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                    Diag.log(KidsCorner.TAG, "the rest of the ride is left out")
                    travels.arrive(ride.to, travels.language)
                },
        )
    }

internal const val KIDS_RIDE_TAG = "kids-ride"
internal const val KIDS_STRAIGHT_THERE_TAG = "kids-straight-there"
private const val LOOKS_AT_THE_SIGN_MS = 1_100L
private val SMALL_PLACE = 56.dp
