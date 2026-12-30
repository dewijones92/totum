@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import com.dewijones92.totum.kids.Cargo
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.OnTheWay
import com.dewijones92.totum.theme.KidsTrunk
import kotlin.math.roundToInt

internal class OnTrack(val track: Track, val travels: Travels, val look: Look, val land: Land)

@Composable
internal fun TheWay(track: Track, travels: Travels, look: Look, night: Boolean) {
    val driving = track.driving
    val ride = driving.ride
    val chapter = ride.to.chapter
    val there = chapter.look.land
    val air = airOfTheRide(night || there.night)
    val land = remember(there, air) { landOf(there.place, air) }
    val travel = remember(driving) { Travel(ride.long) { driving.now.at } }
    val on = remember(track, look, land) { OnTrack(track, travels, look, land) }
    Scenery(there.place, air, look.clock, Modifier.fillMaxSize(), travel)
    Wayside(track, chapter)
    AsTheyCome(track) { nth ->
        val met = ride.meets[nth]
        when (met.what) {
            OnTheWay.SLEEPER -> Sleeper(on, nth)
            OnTheWay.WATER -> Lake(on, nth)
            OnTheWay.HALT -> AHalt(on, nth)
            OnTheWay.TUNNEL -> TunnelBehind(on, nth)
            OnTheWay.FLOCK -> Flock(on, nth)
            OnTheWay.PUDDLE -> Unit
        }
    }
    TheNextPlace(on)
    MangoAboard(track, look)
    val cargo = remember(ride) { Cargo(ride, travels.voyage) }
    val aboard = cargo.aboard(driving.met)
    val rolling = remember(track) { Rolling(track.shot, by = { driving.now.at }) }
    Train(aboard.size, aboard, land, look.clock, Modifier.fillMaxSize(), rolling = rolling)
    AsTheyCome(track) { nth ->
        when (ride.meets[nth].what) {
            OnTheWay.WATER -> Swimmer(on, nth)
            OnTheWay.TUNNEL -> TunnelBefore(on, nth)
            OnTheWay.PUDDLE -> Puddle(on, nth)
            OnTheWay.SLEEPER, OnTheWay.HALT, OnTheWay.FLOCK -> Unit
        }
    }
}

@Composable
private fun AsTheyCome(track: Track, content: @Composable (Int) -> Unit) =
    track.driving.ride.meets.forEachIndexed { nth, met ->
        key(nth) {
            val near by remember(track) { derivedStateOf { track.isNear(track.across(met)) } }
            if (near) content(nth)
        }
    }

@Composable
private fun MangoAboard(track: Track, look: Look) {
    val mascot = LocalMango.current ?: return
    val side = track.dp(1.05f)
    val place = Modifier.offset {
        val foot = Offset(track.shot.wagonAt(Cargo.MANGO), track.rail - track.unit * 0.24f)
        IntOffset((foot.x - side.toPx() * 0.4f).roundToInt(), (foot.y - side.toPx() * 0.95f).roundToInt())
    }
    MangoHere(mascot, look.clock, place.height(side))
}

@Composable
private fun Wayside(track: Track, chapter: Chapter) {
    val driving = track.driving
    val pictures = chapter.wayside.map { rememberPicture(it) }
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val gone = driving.now.at * NEARLY
            val side = unitOf(size) * 0.26f
            for (nth in 0 until (driving.ride.long * NEARLY / APART).toInt() + 3) {
                val x = 0.9f + gone - nth * APART
                if (x < -0.2f || x > 1.2f) continue
                val foot = Offset(x * size.width, size.height * (0.745f + 0.01f * (nth % 2)))
                pictures[nth % pictures.size]?.let { picture(it, foot, side * (1f - 0.2f * (nth % 3))) }
            }
        },
    )
}

@Composable
private fun TheNextPlace(on: OnTrack) {
    val track = on.track
    val near by remember(track) { derivedStateOf { track.isNear(track.acrossTheEnd()) } }
    if (!near) return
    val unit = track.unit
    Spacer(
        Modifier.fillMaxSize().passing(track::acrossTheEnd).drawBehind {
            val post = Size(unit * 0.12f, unit * 1.2f)
            val top = Offset(-post.width / 2, track.rail - post.height)
            drawRoundRect(KidsTrunk, top, post, CornerRadius(unit * 0.05f))
        },
    )
    val side = track.dp(1.3f)
    RoundPlace(
        track.driving.ride.to,
        on.travels.voyage,
        side,
        Modifier.beside(track, side, up = 0.8f, across = track::acrossTheEnd),
    )
}

private val Chapter.wayside: List<String>
    get() = when (this) {
        Chapter.BIRTHDAY -> listOf("barn", "🚜", "🎈", "🏠")
        Chapter.VALLEY -> listOf("🌿", "🥚", "🌋", "🦴")
        Chapter.HARBOUR -> listOf("🏠", "⚓", "bridge", "🏠")
        Chapter.MEADOW -> listOf("🌿", "🎵", "barn", "🥁")
        Chapter.SEA -> listOf("🐚", "castle", "⛵", "🚩")
        Chapter.MARKET -> listOf("stall", "🏮", "🍎", "temple lit")
        Chapter.FESTIVAL -> listOf("🎡", "🏮", "temple", "🎈")
    }

private const val NEARLY = 0.8f
private const val APART = 0.41f
