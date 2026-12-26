package com.dewijones92.totum.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.quick.KeepOutOfReports
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kidlock.UnlockCorner
import com.dewijones92.totum.kids.CountRound
import com.dewijones92.totum.kids.FindRound
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.ListenRound
import com.dewijones92.totum.kids.PairsRound
import com.dewijones92.totum.kids.Picture
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsWindows
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import com.dewijones92.totum.ui.player.FullscreenEffect
import kotlinx.coroutines.delay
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
    val label = stringResource(R.string.kids_stage)
    Box(Modifier.fillMaxSize().testTag(KIDS_STAGE_TAG).semantics { contentDescription = label }) {
        CompositionLocalProvider(LocalDriver provides driver) {
            KidsGames(remember { corner.rounds() }, corner.inTheGames, pace = rememberPace())
        }
        if (!pinned) UnlockCorner(kidLock, Modifier.align(Alignment.TopStart).safeDrawingPadding())
    }
}

@Composable
internal fun KidsGames(
    rounds: Rounds,
    voice: KidsVoice,
    first: Round? = null,
    weather: Weather = askedWeather(),
    firstToPass: Int = remember { Random.nextInt(ANYBODY) },
    pace: Pace = remember { Pace() },
) {
    var round by remember { mutableStateOf(first) }
    val halt = remember { Halt() }
    val company = rememberCompany()
    val clock = rememberSceneClock(watched = company.here)
    val speed = rememberAnimatorScale()
    val moves = speed > 0f
    val now = round
    val air = Air(
        night = MaterialTheme.colorScheme.background.luminance() < DARK,
        weather = weather,
        firstToPass = firstToPass.takeIf { now == null },
        falls = pace.falls || asked("kids_falls") == "1",
    )
    SideEffect { pace.now(showing(now, halt), falling = weather.falls) }
    LaunchedEffect(Unit) { Diag.log(KidsCorner.TAG, "this visit has ${weather.name.lowercase()}, moving=$moves") }
    val land = landOf(now?.let(::placeOf) ?: halt.place, air)
    BoxWithConstraints(Modifier.fillMaxSize().background(land.sky.last()).noticing(company)) {
        val room = roomIn(constraints)
        val look = Look(land, clock, room)
        Landscape(now?.let(::placeOf) ?: halt.place, air, clock, halt)
        halt.travelling?.let { BehindTheTrain(it, room.stage, air) }
        Blooms(land.petals)
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (now == null) {
                val corner = Modifier.align(if (room.wide) Alignment.TopEnd else Alignment.TopCenter)
                AnimatedVisibility(halt.travelling == null, corner, fadeIn(), ExitTransition.None) { WhoDrives(room) }
                Station(rounds.games, air.night, halt, look, voice) { game ->
                    round = rounds.next(game)?.also { next ->
                        Diag.log(KidsCorner.TAG, "a round of ${game.name.lowercase()} in ${next.language.englishName}")
                        voice.say(listOfNotNull(next.prompt))
                    }
                }
            } else {
                RoundScreen(
                    round = now,
                    look = look,
                    voice = voice,
                    onTap = { spot ->
                        val turn = now.tap(spot)
                        round = turn.round
                        voice.say(turn.say)
                    },
                    onHome = {
                        voice.stop()
                        round = null
                    },
                    onFull = {
                        halt.depart(now, room.friends, moves)
                        round = null
                    },
                )
            }
        }
        if (now?.finished == true || halt.travelling != null) Petals()
        halt.travelling?.let {
            BeforeTheTrain(it, room.stage, air)
            AnyTouchSkips(it)
        }
    }
    halt.trip?.let { Rolls(it, speed) }
}

@Composable
private fun Rolls(trip: Trip, speed: Float) = LaunchedEffect(trip, trip.over) {
    Diag.log(KidsCorner.TAG, if (trip.over) "the train is in the meadow" else "the train leaves for the meadow")
    withContext(MovesAt(speed)) { if (trip.over) trip.settle() else trip.go() }
}

private fun showing(round: Round?, halt: Halt): Showing = when {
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

@Composable
private fun RoundScreen(
    round: Round,
    look: Look,
    voice: KidsVoice,
    onTap: (Int) -> Unit,
    onHome: () -> Unit,
    onFull: () -> Unit,
) {
    val full by rememberUpdatedState(onFull)
    val here = remember { Animatable(1f) }
    LaunchedEffect(round.finished) {
        if (round.finished) {
            delay(STANDS_MS)
            here.animateTo(0f, tween(FADES_MS))
            full()
        }
    }
    val fades = Modifier.graphicsLayer {
        alpha = here.value
        translationY = (here.value - 1f) * size.height * RISES
    }
    Column(Modifier.fillMaxSize()) {
        RoundAt(round, look, voice, onTap, onHome, Modifier.weight(1f).then(fades))
        Train(
            wagons = round.wagons,
            aboard = round.aboard,
            land = look.land,
            clock = look.clock,
            tallest = look.room.train,
        )
    }
}

@Composable
private fun RoundAt(
    round: Round,
    look: Look,
    voice: KidsVoice,
    onTap: (Int) -> Unit,
    onHome: () -> Unit,
    modifier: Modifier,
) = Column(modifier) {
    val again = { voice.say(listOfNotNull(round.prompt)) }.takeIf { round is FindRound && !round.finished }
    if (look.room.wide) {
        Row(Modifier.weight(1f).padding(horizontal = EDGE).padding(top = EDGE)) {
            Column(Modifier.width(WIDE_SIDE).fillMaxHeight(), Arrangement.SpaceBetween) {
                LanguageName(round)
                if (again != null) Teller(voice, look.clock, TELLER * WIDE_TELLER, again)
            }
            Box(Modifier.weight(1f)) { ChangingBoard(round, look.clock, onTap) }
            Box(Modifier.width(WIDE_SIDE), contentAlignment = Alignment.TopEnd) { HomeButton(onHome) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = EDGE)) {
            Spacer(Modifier.size(CORNER))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { LanguageName(round) }
            HomeButton(onHome)
        }
        Box(Modifier.weight(1f).padding(horizontal = EDGE)) { ChangingBoard(round, look.clock, onTap) }
        if (again != null) Teller(voice, look.clock, TELLER, again, Modifier.padding(start = EDGE, top = EDGE))
    }
}

@Composable
private fun LanguageName(round: Round) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    itemVerticalAlignment = Alignment.CenterVertically,
    modifier = Modifier
        .background(KIDS_PAPER, RoundedCornerShape(20.dp))
        .padding(horizontal = 12.dp, vertical = 8.dp)
        .testTag(KIDS_LANGUAGE_TAG)
        .semantics(mergeDescendants = true) {},
) {
    WavingFlag(round.language, FLAG)
    val names = listOf(round.language.ownName, round.language.englishName).distinct()
    Column {
        names.forEachIndexed { nth, name ->
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (nth == 0) FontWeight.Bold else FontWeight.Normal,
                color = KidsInk,
            )
        }
    }
}

@Composable
private fun HomeButton(onOver: () -> Unit) {
    val home = stringResource(R.string.kids_home)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(CORNER)
            .testTag(KIDS_HOME_TAG)
            .semantics { contentDescription = home }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onOver)
            .padding(6.dp)
            .shadow(4.dp, CircleShape)
            .background(KidsLight, CircleShape),
    ) { Drawn("🏠", 40.dp) }
}

@Composable
private fun ChangingBoard(round: Round, clock: FloatState, onTap: (Int) -> Unit) = AnimatedContent(
    targetState = round,
    contentKey = { (it as? FindRound)?.found },
    transitionSpec = {
        val comes = tween<Float>(COMES_MS, delayMillis = CHEERS_MS)
        (fadeIn(comes) + scaleIn(comes, initialScale = 0.8f)).togetherWith(fadeOut(tween(COMES_MS, CHEERS_MS)))
    },
    label = "the next question",
) { shown ->
    Board(shown, clock) { spot -> if (!transition.isRunning) onTap(spot) }
}

@Composable
private fun Board(round: Round, clock: FloatState, onTap: (Int) -> Unit) = when (round) {
    is ListenRound -> Pictures(round, round.pictures, clock, onTap)
    is FindRound -> Pictures(round, round.choices.ifEmpty { listOf(round.questions.last().target) }, clock, onTap)
    is CountRound -> PictureGrid(round.wagons) { spot, side ->
        val number = (round.counted.indexOf(spot) + 1).takeIf { it > 0 }
        PictureCard(
            spot = spot,
            side = side,
            drawn = round.thing,
            spoken = number?.toString() ?: round.thing,
            clock = clock,
            onTap = { onTap(spot) },
            window = KidsWindows[if (number == null) COUNTED_NOT_YET else COUNTED],
            number = number,
        )
    }
    is PairsRound -> PictureGrid(round.cards.size) { spot, side ->
        val up = round.faceUp(spot)
        PictureCard(
            spot = spot,
            side = side,
            drawn = round.cards[spot].drawn,
            spoken = if (up) spokenAs(round.cards[spot], round) else stringResource(R.string.kids_card_hidden),
            clock = clock,
            onTap = { onTap(spot) },
            faceDown = !up,
        )
    }
}

@Composable
private fun Pictures(round: Round, pictures: List<Picture>, clock: FloatState, onTap: (Int) -> Unit) =
    PictureGrid(pictures.size) { spot, side ->
        key(pictures[spot].word.id.value) {
            PictureCard(
                spot = spot,
                side = side,
                drawn = pictures[spot].drawn,
                spoken = spokenAs(pictures[spot], round),
                clock = clock,
                onTap = { onTap(spot) },
            )
        }
    }

private fun spokenAs(picture: Picture, round: Round) = picture.word.written.getValue(round.language)

internal val Game.drawn: String
    get() = when (this) {
        Game.LISTEN -> "👂"
        Game.FIND -> "🔍"
        Game.COUNT -> "🔢"
        Game.PAIRS -> "🃏"
    }

internal val Game.title: Int
    get() = when (this) {
        Game.LISTEN -> R.string.kids_game_listen
        Game.FIND -> R.string.kids_game_find
        Game.COUNT -> R.string.kids_game_count
        Game.PAIRS -> R.string.kids_game_pairs
    }

internal val Game.detail: Int
    get() = when (this) {
        Game.LISTEN -> R.string.kids_game_listen_detail
        Game.FIND -> R.string.kids_game_find_detail
        Game.COUNT -> R.string.kids_game_count_detail
        Game.PAIRS -> R.string.kids_game_pairs_detail
    }

const val KIDS_STAGE_TAG = "kids-stage"
internal const val KIDS_LANGUAGE_TAG = "kids-language"
internal const val KIDS_HOME_TAG = "kids-home"
private val TELLER = 92.dp
private val WIDE_SIDE = 148.dp
private val FLAG = 48.dp
private const val WIDE_TELLER = 0.8f
private const val CHEERS_MS = 800
internal val KIDS_PAPER = KidsLight.copy(alpha = 0.95f)
internal const val STANDS_MS = 1_000L
internal const val FADES_MS = 400
private const val RISES = 0.08f
private const val ANYBODY = 99
private const val COMES_MS = 250
private const val COUNTED_NOT_YET = 1
private const val COUNTED = 0

@Composable
private fun asked(what: String): String? {
    val settings = androidx.compose.ui.platform.LocalContext.current.contentResolver
    return remember { android.provider.Settings.Global.getString(settings, what) }
}

@Composable
private fun askedWeather(): Weather {
    val settings = androidx.compose.ui.platform.LocalContext.current.contentResolver
    return remember {
        Weather.entries.firstOrNull { it.name == android.provider.Settings.Global.getString(settings, "kids_weather") }
            ?: Weather.entries.random()
    }
}
