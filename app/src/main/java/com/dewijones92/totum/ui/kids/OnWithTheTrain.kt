package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.Luggage
import com.dewijones92.totum.kids.isQuiet
import com.dewijones92.totum.theme.KidsPaints
import kotlinx.coroutines.delay
import kotlin.math.sin

internal class WayOn(val go: () -> Unit, val leaves: (() -> Unit)? = null)

@Composable
internal fun rememberWayOn(
    travels: Travels,
    done: Boolean,
    luggage: () -> Luggage = { travels.voyage.luggage },
    ends: suspend () -> Unit = {},
): WayOn? {
    val company = LocalCompany.current
    var plays by remember { mutableStateOf(false) }
    LaunchedEffect(done) {
        if (!done) return@LaunchedEffect
        travels.makes(luggage())
        travels.settles(STANDS_MS * 2)
        ends()
        travels.settles(STANDS_MS)
        if (!company.stays) return@LaunchedEffect travels.finish(luggage())
        Diag.log(KidsCorner.TAG, "what was made stays to play with until the train is touched")
        plays = true
    }
    if (!plays) return null
    return WayOn(
        go = { travels.finish(luggage(), drivesOn = company.stays) },
        leaves = { travels.finish(luggage()) },
    )
}

@Composable
internal fun OnWithTheTrain(clock: FloatState, way: WayOn, modifier: Modifier) {
    val spoken = stringResource(R.string.kids_go_on)
    var points by remember { mutableStateOf(false) }
    PointsAtTheTrain(way.leaves) { points = it }
    Box(modifier.size(TRAIN_BUTTON), Alignment.Center) {
        if (points) {
            val ring = Modifier.requiredSize(TRAIN_BUTTON * RING).testTag(KIDS_GLOW_TAG)
            Spacer(ring.drawBehind { ringing(clock.floatValue, round = 0.5f) })
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .testTag(KIDS_GO_ON_TAG)
                .semantics { contentDescription = spoken }
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { way.go() }
                .posed { poseOf(Manner.HOP, 1f, clock.floatValue * 2f, seed = 0) }
                .shadow(4.dp, CircleShape)
                .background(KidsPaints[2], CircleShape),
        ) { Drawn("🚂", TRAIN_BUTTON * 0.7f, Modifier.graphicsLayer { scaleX = -1f }) }
        if (points) {
            val presses = Modifier.testTag(KIDS_HAND_TAG).graphicsLayer {
                translationX = size.width * 0.2f
                translationY = size.height * (0.42f + 0.12f * sin(clock.floatValue * PRESSES))
            }
            Drawn("✋", TRAIN_BUTTON * 0.86f, presses)
        }
    }
}

@Composable
private fun PointsAtTheTrain(leaves: (() -> Unit)?, points: (Boolean) -> Unit) {
    val company = LocalCompany.current
    val practice = LocalPractice.current
    val voice = LocalVoice.current
    val quiet by rememberUpdatedState(leaves)
    val isDone = leaves != null
    var answered by remember { mutableIntStateOf(practice.asked) }
    DisposableEffect(practice, isDone) {
        if (isDone) practice.helperComes()
        onDispose { if (isDone) practice.helperGoes() }
    }
    LaunchedEffect(company.touches, company.held, company.here, practice.asked, isDone) {
        points(false)
        if (company.held || !company.here) return@LaunchedEffect
        val soon = if (isDone) FIRST_POINTS_MS else BESIDE_ANOTHER_HAND_MS
        val first = if (isDone && practice.asked > answered) 0L else soon
        answered = practice.asked
        for (silence in listOf(first, POINTS_AGAIN_MS)) {
            voice.isQuiet(silence)
            practice.showed()
            company.isBack()
            if (!company.stays) break
            practice.showing {
                points(true)
                delay(POINTS_FOR_MS)
                points(false)
            }
        }
        if (!isDone) return@LaunchedEffect
        voice.isQuiet(LEAVES_AFTER_MS)
        company.isBack()
        Diag.log(KidsCorner.TAG, "nobody touches what was made any more, so the train goes on")
        quiet?.invoke()
    }
}

internal const val KIDS_GO_ON_TAG = "kids-go-on"
internal const val FIRST_POINTS_MS = 8_000L
internal const val POINTS_AGAIN_MS = 10_000L
internal const val POINTS_FOR_MS = 2_400L
internal const val LEAVES_AFTER_MS = 8_000L
private const val BESIDE_ANOTHER_HAND_MS = 20_000L
private const val RING = 1.24f
private const val PRESSES = 5f
private val TRAIN_BUTTON = 84.dp
