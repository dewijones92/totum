package com.dewijones92.totum.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.quick.KeepOutOfReports
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.hears
import com.dewijones92.totum.kids.times
import com.dewijones92.totum.ui.common.UnlockIcon
import com.dewijones92.totum.ui.common.UnlockLook
import com.dewijones92.totum.ui.common.bringsUpTheWayOut
import com.dewijones92.totum.ui.common.rememberUnlockPeek
import com.dewijones92.totum.ui.player.FullscreenEffect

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
                    progress = { corner.progress.value },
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

const val KIDS_STAGE_TAG = "kids-stage"
internal const val WAY_OUT_STAYS_MS = 10_000L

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
