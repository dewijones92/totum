package com.dewijones92.totum.ui.kids

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.quick.KeepOutOfReports
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kids.Effort
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.did
import com.dewijones92.totum.kids.hears
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.kids.mango.Squeak
import com.dewijones92.totum.kids.mango.Wardrobe
import com.dewijones92.totum.kids.times
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.ui.common.UnlockIcon
import com.dewijones92.totum.ui.common.UnlockLook
import com.dewijones92.totum.ui.common.bringsUpTheWayOut
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import com.dewijones92.totum.ui.common.rememberUnlockPeek
import com.dewijones92.totum.ui.player.FullscreenEffect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.random.Random

@Composable
fun KidsCornerStage(corner: KidsCorner, kidLock: KidLock) {
    val pinned by kidLock.pinnedBySystem.collectAsStateWithLifecycle()
    val driver by corner.driver.seen.collectAsStateWithLifecycle()
    if (driver.driver.there) KeepOutOfReports()
    BackHandler { Diag.log(KidsCorner.TAG, "back pressed while locked; ignored") }
    FullscreenEffect(active = true, lockLandscape = false)
    DisposableEffect(Unit) {
        corner.inTheGames.open()
        corner.sayHello()
        onDispose {
            corner.inTheGames.close()
            Diag.log(KidsCorner.TAG, "closed")
        }
    }
    LaunchedEffect(Unit) { corner.inTheGames.hushForAlarms() }
    LaunchedEffect(Unit) { corner.inTheGames.keepsMusicUnder() }
    LaunchedEffect(Unit) { corner.driver.open() }
    var there by remember { mutableStateOf(true) }
    LifecycleStartEffect(Unit) {
        there = true
        corner.inTheGames.returns()
        onStopOrDispose {
            there = false
            corner.inTheGames.leaves()
        }
    }
    var tune by remember { mutableStateOf<Tune?>(null) }
    LaunchedEffect(tune, there) { corner.hears(tune.takeIf { there }) }
    WithAWayOut(pinned, { why -> kidLock.unlock("$why, in the games (Android has not pinned the app)") }) {
        CompositionLocalProvider(LocalDriver provides driver) {
            val travels = remember {
                Travels(
                    first = corner.voyage(),
                    settings = corner.settings.value,
                    everything = corner.inTheGames,
                    recorded = corner.recorded,
                    grows = Grows({ corner.progress.value }, corner.settings.value.languages, corner::follows),
                    keep = corner::keep,
                )
            }
            KidsGames(
                rounds = remember { corner.rounds() },
                voice = corner.inTheGames,
                pace = rememberPace(),
                travels = travels,
                played = corner::played,
                endsInMs = corner::visitEndsInMs,
                practice = remember { Practice(known = { corner.progress.value.times(it) }, did = corner::did) },
                hears = { tune = it },
            )
        }
    }
}

/** The padlock over the games stands in the one place they leave free, whichever way the screen is held (ADR 298). */
@Composable
internal fun WithAWayOut(pinned: Boolean, onUnlock: (why: String) -> Unit, games: @Composable () -> Unit) {
    val label = stringResource(R.string.kids_stage)
    val peek = rememberUnlockPeek(KidsCorner.TAG, shows = "the unlock icon", staysMs = WAY_OUT_STAYS_MS)
    val touches = if (pinned) {
        Modifier
    } else {
        Modifier.bringsUpTheWayOut(peek, stringResource(R.string.locked_show_controls))
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().testTag(KIDS_STAGE_TAG).semantics { contentDescription = label }.then(touches),
    ) {
        CompositionLocalProvider(LocalAWayOutMayCome provides !pinned, content = games)
        if (!pinned) {
            val wide = roomIn(constraints).wide
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                UnlockIcon(peek, if (wide) UNDER_HOME else TOP_LEFT, onUnlock)
            }
        }
    }
}

@Composable
internal fun KidsGames(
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
    val isReadAloud = rememberScreenReader()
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
        falls = pace.keepsUp,
    )
    SideEffect {
        visit.tells = mascot::feels
        travels?.tells = mascot::feels
        travels?.let { practice.here.tells = it::happens }
        practice.here.seesNoHands = isReadAloud
    }
    SideEffect { pace.now(showing(evening, away, now, halt), falling = weather.falls) }
    LaunchedEffect(evening) {
        if (!evening) return@LaunchedEffect
        voice.stop()
        mascot.feels(Happening.Bedtime)
    }
    val tune = tuneFor(evening, away).takeIf { company.here }
    LaunchedEffect(tune) { hears(tune) }
    LaunchedEffect(Unit) { Diag.log(KidsCorner.TAG, "this visit has ${weather.name.lowercase()}, moving=$moves") }
    val land = landOf(now?.let(::placeOf) ?: halt.place, air)
    CompositionLocalProvider(
        LocalWritten provides written,
        LocalMango provides mascot,
        LocalRewards provides visit.rewards,
        LocalPractice provides practice,
        LocalClock provides clock,
        LocalCompany provides company,
        LocalVoice provides voice,
        LocalKeepsUp provides pace.keepsUp,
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
    Diag.log(KidsCorner.TAG, if (trip.over) "the train is in the meadow" else "the train leaves for the meadow")
    withContext(MovesAt(speed)) { if (trip.over) trip.settle() else trip.go() }
}

private fun tuneFor(evening: Boolean, away: Travels?): Tune? = when {
    evening -> null
    away != null -> away.tune
    else -> Tune.GAMES
}

private fun showing(evening: Boolean, away: Travels?, round: Round?, halt: Halt): Showing = when {
    evening -> Showing.EVENING
    away?.ride != null -> Showing.RIDE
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
            if (trip == null || !rolls) Travel.NONE else Travel(Travel.BY_THE_TRIP) { trip.travelled(sight.scene) }
        }
        Scenery(sight.place, air, clock, travel = travel)
    }
}

const val KIDS_STAGE_TAG = "kids-stage"
internal const val KIDS_TO_THE_MAP_TAG = "kids-to-the-map"
internal val KIDS_PAPER = KidsLight.copy(alpha = 0.95f)
internal const val WAY_OUT_STAYS_MS = 10_000L
private const val ANYBODY = 99
private val TOP_LEFT = UnlockLook(
    at = Alignment.TopStart,
    away = PaddingValues(start = 8.dp, top = 8.dp, end = EDGE + CORNER + EDGE),
    iconFirst = true,
    quiet = true,
)
private val UNDER_HOME = UnlockLook(
    at = Alignment.TopEnd,
    away = PaddingValues(start = EDGE, top = EDGE + CORNER, end = EDGE),
    quiet = true,
)
