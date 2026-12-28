@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import com.dewijones92.totum.kids.Friend
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.joinedBy

internal class Trip(
    val scene: Int,
    val from: Place,
    val aboard: List<String>,
    val leaving: List<Friend>,
    straightThere: Boolean,
) {
    val way = Animatable(0f)
    val hopped = Animatable(0f)
    val settled = Animatable(if (straightThere) 1f else 0f)
    var over by mutableStateOf(straightThere)
        private set
    val through by derivedStateOf { over || way.value >= INSIDE }
    val seen: Int get() = if (through) scene + 1 else scene

    fun travelled(inScene: Int): Float = when {
        inScene == scene -> way.value
        over -> 0f
        else -> way.value - WAY
    }

    fun hop(wagon: Int): Float {
        if (over) return 1f
        val starts = (1f - ONE_HOP) * wagon / leaving.lastIndex.coerceAtLeast(1)
        return ((hopped.value - starts) / ONE_HOP).coerceIn(0f, 1f)
    }

    fun gone(wagon: Int): Boolean = wagon < leaving.size && hop(wagon) > 0f

    fun shot(stage: Stage): Shot =
        if (over) {
            stage.arrived(aboard.size).toward(stage.atRest(aboard.size), settled.value)
        } else {
            stage.onTheWay(way.value, aboard.size)
        }

    suspend fun go() {
        way.animateTo(WAY, tween(ROLLS_MS, easing = CubicBezierEasing(0.35f, 0.05f, 0.6f, 0.95f)))
        hopped.animateTo(1f, tween(HOPS_MS, easing = LinearEasing))
        over = true
    }

    suspend fun settle() {
        settled.animateTo(1f, tween(SETTLES_MS, easing = FastOutSlowInEasing))
    }

    fun skip() {
        over = true
    }

    companion object {
        const val WAY = 3.65f
        const val INSIDE = 2.25f
        const val ROLLS_MS = 4_900
        const val HOPS_MS = 1_700
        const val SETTLES_MS = 450
        private const val ONE_HOP = 0.45f
    }
}

internal class MovesAt(override val scaleFactor: Float) : MotionDurationScale

internal class Halt {
    var trip by mutableStateOf<Trip?>(null)
        private set
    var friends by mutableStateOf(emptyList<Friend>())
        private set
    val travelling: Trip? get() = trip?.takeUnless(Trip::over)
    val scene: Int get() = trip?.seen ?: 0
    val place: Place get() = trip?.takeUnless(Trip::through)?.from ?: Place.MEADOW

    val aboard: List<String?>
        get() = trip?.let { if (it.over) stillAboard(it.aboard, it.leaving.size) else it.aboard } ?: FIRST_LOADS

    val abed: List<String>
        get() = (friends.map(Friend::drawn) + aboard.filterNotNull() + FIRST_LOADS).distinct().take(FIRST_LOADS.size)

    fun shot(stage: Stage): Shot = trip?.shot(stage) ?: stage.atRest(FIRST_LOADS.size)

    fun depart(round: Round, room: Int, moves: Boolean) {
        val arriving = round.friends
        friends = friends.joinedBy(arriving, room)
        trip = Trip(
            scene = scene,
            from = placeOf(round),
            aboard = round.aboard,
            leaving = arriving.take(room),
            straightThere = !moves,
        )
    }

    private companion object {
        val FIRST_LOADS = listOf("🐶", "🐉", "🦖")
    }
}

internal fun stillAboard(aboard: List<String>, left: Int): List<String?> =
    aboard.mapIndexed { wagon, load -> load.takeUnless { wagon < left } }
