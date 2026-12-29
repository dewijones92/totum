package com.dewijones92.totum.ui.kids

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Effort
import com.dewijones92.totum.kids.KIDS_LOG
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.R
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.kids.mango.Squeak
import com.dewijones92.totum.kids.mango.Wardrobe
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.random.Random

@Composable
fun KidsGames(
    rounds: Rounds,
    voice: KidsVoice,
    first: Round? = null,
    weather: Weather = remember { Weather.entries.random() },
    firstToPass: Int = remember { Random.nextInt(ANYBODY) },
    pace: Pace = remember { Pace() },
    travels: Travels? = null,
    played: (Round, Effort) -> Boolean = { _, _ -> false },
    endsInMs: () -> Long? = { null },
    practice: Practice = remember { Practice() },
    hears: (Tune?) -> Unit = {},
) {
    val visit = remember { Visit(rounds, voice, first, played) }
    val halt = remember { Halt() }
    val company = rememberCompany(endsInMs)
    val clock = rememberSceneClock(watched = company.here)
    val mascot = rememberMascot(clock, travels?.voyage?.wardrobe ?: Wardrobe()) { Squeak.of(it)?.let(voice::squeak) }
    Listens(mascot, voice)
    val speed = rememberAnimatorScale()
    val moves = speed > 0f
    val now = visit.round
    val away = travels?.onTheMap(visit, halt)
    val evening = isEvening(now == null && halt.travelling == null && travels?.busy != true, endsInMs)
    val saying = voice.saying.collectAsStateWithLifecycle()
    val written = remember { Written(rounds.settings, saying) }
    val air = Air(
        night = MaterialTheme.colorScheme.background.luminance() < DARK,
        weather = weather,
        firstToPass = firstToPass.takeIf { now == null },
        falls = pace.falls,
    )
    SideEffect {
        visit.tells = mascot::feels
        travels?.tells = mascot::feels
    }
    SideEffect { pace.now(showing(evening, away, now, halt), falling = weather.falls) }
    LaunchedEffect(evening) {
        if (!evening) return@LaunchedEffect
        voice.stop()
        mascot.feels(Happening.Bedtime)
    }
    val tune = tuneFor(evening, away).takeIf { company.here }
    LaunchedEffect(tune) { hears(tune) }
    LaunchedEffect(Unit) { Diag.log(KIDS_LOG, "this visit has ${weather.name.lowercase()}, moving=$moves") }
    val land = landOf(now?.let(::placeOf) ?: halt.place, air)
    CompositionLocalProvider(
        LocalWritten provides written,
        LocalMango provides mascot,
        LocalRewards provides visit.rewards,
        LocalPractice provides practice,
        LocalClock provides clock,
        LocalCompany provides company,
        LocalVoice provides voice,
    ) {
        val touched = Modifier.noticing(company, mascot::looksAt) {
            practice.touched()
            mascot.feels(Happening.Touched)
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(land.sky.last()).then(touched)) {
            val room = roomIn(constraints)
            val look = Look(land, clock, room)
            SideEffect { visit.fits(room.low) }
            when {
                evening -> Evening(visit.goodNight(away?.language), halt.abed, air, look, voice)
                away != null -> VoyageScreen(away, visit, look, air.night)
                else -> AtTheTrain(visit, halt, look, air, voice, travels, moves)
            }
        }
    }
    halt.trip?.let { Rolls(it, speed) }
}

@Composable
private fun AtTheTrain(
    visit: Visit,
    halt: Halt,
    look: Look,
    air: Air,
    voice: KidsVoice,
    travels: Travels?,
    moves: Boolean,
) {
    val now = visit.round
    val room = look.room
    Landscape(now?.let(::placeOf) ?: halt.place, air, look.clock, halt)
    halt.travelling?.let { BehindTheTrain(it, room.stage, air) }
    Blooms(look.land.petals)
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (now == null) {
            TheFourGames(visit, air.night, halt, look, voice, travels)
        } else {
            RoundScreen(now, visit, look, voice) {
                voice.squeak(Noise.TOOT.sound)
                halt.depart(now, room.friends, moves)
                visit.over()
            }
        }
    }
    if (now?.finished == true || halt.travelling != null) Petals()
    halt.travelling?.let {
        BeforeTheTrain(it, room.stage, air)
        AnyTouchSkips(it)
    }
}

@Composable
private fun Listens(mascot: Mascot, voice: KidsVoice) = LaunchedEffect(mascot, voice) {
    voice.saying.map { it != null }.distinctUntilChanged().drop(1).collect { speaks ->
        mascot.feels(if (speaks) Happening.Asked else Happening.AskedAndDone)
    }
}

private fun Travels.onTheMap(visit: Visit, halt: Halt): Travels? =
    takeIf { !playground && visit.round == null && halt.travelling == null }

@Composable
private fun BoxScope.TheFourGames(
    visit: Visit,
    night: Boolean,
    halt: Halt,
    look: Look,
    voice: KidsVoice,
    travels: Travels?,
) {
    val wide = look.room.wide
    val corner = Modifier.align(if (wide) Alignment.TopEnd else Alignment.TopCenter)
    AnimatedVisibility(halt.travelling == null, corner, fadeIn(), ExitTransition.None) { WhoDrives(look.room) }
    Station(visit, night, halt, look, voice)
    if (travels != null && halt.travelling == null) {
        ToTheMap(travels, Modifier.align(if (wide) Alignment.TopStart else Alignment.TopEnd))
    }
}

@Composable
private fun ToTheMap(travels: Travels, modifier: Modifier) {
    val spoken = stringResource(R.string.kids_map)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(CORNER)
            .testTag(KIDS_TO_THE_MAP_TAG)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                travels.toTheMap()
            }
            .padding(6.dp)
            .shadow(4.dp, CircleShape)
            .background(KidsMapSea, CircleShape),
    ) { Drawn("castle", 42.dp) }
}

@Composable
private fun Rolls(trip: Trip, speed: Float) = LaunchedEffect(trip, trip.over) {
    Diag.log(KIDS_LOG, if (trip.over) "the train is in the meadow" else "the train leaves for the meadow")
    withContext(MovesAt(speed)) { if (trip.over) trip.settle() else trip.go() }
}

private fun tuneFor(evening: Boolean, away: Travels?): Tune? = when {
    evening -> null
    away != null -> away.tune
    else -> Tune.GAMES
}

private fun showing(evening: Boolean, away: Travels?, round: Round?, halt: Halt): Showing = when {
    evening -> Showing.EVENING
    away != null -> Showing.VOYAGE
    round != null -> Showing.GAME
    halt.travelling != null -> Showing.JOURNEY
    else -> Showing.FIRST_SCREEN
}

private data class Sight(val place: Place, val scene: Int)

@Composable
private fun Landscape(place: Place, air: Air, clock: FloatState, halt: Halt) {
    val trip = halt.trip
    Crossfade(Sight(place, halt.scene), label = "the place changes") { sight ->
        val rolls = trip != null && (!trip.over || sight.scene == trip.scene)
        val travel = remember(trip, rolls) {
            if (trip == null || !rolls) Travel.NONE else Travel(far = true) { trip.travelled(sight.scene) }
        }
        Scenery(sight.place, air, clock, travel = travel)
    }
}

const val KIDS_TO_THE_MAP_TAG = "kids-to-the-map"
val KIDS_PAPER = KidsLight.copy(alpha = 0.95f)
private const val ANYBODY = 99
