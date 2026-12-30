package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp

@Composable
internal fun WholeStop(
    travels: Travels,
    look: Look,
    asked: String,
    done: Boolean,
    first: List<String> = listOf(asked),
    ends: suspend () -> Unit = {},
    asks: () -> Unit = { travels.say(first) },
    ground: @Composable () -> Unit,
    content: @Composable BoxScope.(Board) -> Unit,
) {
    val practice = LocalPractice.current
    LaunchedEffect(Unit) {
        practice.here.begins()
        travels.say(first)
    }
    LaunchedEffect(done) {
        if (!done) return@LaunchedEffect
        travels.settles(STANDS_MS * 2)
        ends()
        travels.settles(STANDS_MS)
        travels.finish(travels.voyage.luggage)
    }
    ground()
    val again = asks.takeUnless { done }
    StopScreen(travels, look, travels.voice, asked, asks = again) {
        OnABoard(Modifier.noticesAHand(practice), content)
    }
    if (done) Petals()
}

private fun Modifier.noticesAHand(practice: Practice) = pointerInput(practice) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        practice.here.hand()
    }
}

@Composable
internal fun GroundAt(place: Place, look: Look, night: Boolean = false, sand: Boolean = false) =
    Scenery(place, airOfTheRide(night), look.clock, Modifier.fillMaxSize(), sand = sand)

@Composable
internal fun Hopping(drawn: String, side: Dp, now: Boolean, look: Look, modifier: Modifier = Modifier) =
    Hops(now, look, modifier) { Drawn(drawn, side) }

@Composable
internal fun Hops(now: Boolean, look: Look, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val lively = rememberLively()
    LaunchedEffect(now) { if (now) lively.touch() }
    val pose = Modifier.sparkling(lively).posed { poseOf(Manner.HOP, lively.at, look.clock.floatValue, seed = 0) }
    Box(modifier.then(pose)) { content() }
}
