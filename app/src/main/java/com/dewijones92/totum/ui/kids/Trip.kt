@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.kids.Friend
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.joinedBy

internal class Trip(
    val scene: Int,
    val from: Place,
    val aboard: List<String>,
    val leaving: List<String>,
    straightThere: Boolean,
) {
    val way = Animatable(0f)
    val hopped = Animatable(0f)
    var over by mutableStateOf(straightThere)
        private set
    val through by derivedStateOf { over || way.value >= INSIDE }
    val stands by derivedStateOf { hopped.value > 0f }
    val seen: Int get() = if (through) scene + 1 else scene

    fun travelled(inScene: Int): Float = when {
        inScene == scene -> way.value
        over -> 0f
        else -> way.value - WAY
    }

    suspend fun go() {
        if (over) return
        way.animateTo(WAY, tween(ROLLS_MS, easing = CubicBezierEasing(0.35f, 0.05f, 0.6f, 0.95f)))
        hopped.animateTo(1f, tween(HOPS_MS, easing = LinearEasing))
        over = true
    }

    fun skip() {
        over = true
    }

    companion object {
        const val WAY = 3.25f
        const val INSIDE = 1.87f
        const val ROLLS_MS = 5_000
        const val HOPS_MS = 1_000
    }
}

internal class Halt {
    var trip by mutableStateOf<Trip?>(null)
        private set
    var friends by mutableStateOf(emptyList<Friend>())
        private set
    val travelling: Trip? get() = trip?.takeUnless(Trip::over)
    val scene: Int get() = trip?.seen ?: 0
    val place: Place get() = trip?.takeUnless(Trip::through)?.from ?: Place.MEADOW

    val aboard: List<String?>
        get() = trip?.let { if (it.over || it.stands) stillAboard(it.aboard, it.leaving) else it.aboard } ?: FIRST_LOADS

    fun depart(round: Round, arriving: List<Friend>, room: Int, moves: Boolean) {
        val before = friends
        friends = before.joinedBy(arriving, room)
        trip = Trip(
            scene = scene,
            from = placeOf(round),
            aboard = round.aboard,
            leaving = friends.filter { it in arriving }.map(Friend::drawn),
            straightThere = !moves,
        )
    }

    private companion object {
        val FIRST_LOADS = listOf("🐶", "🐉", "🦖")
    }
}

internal fun stillAboard(aboard: List<String>, leaving: List<String>): List<String?> {
    val off = leaving.map(aboard::indexOf)
    return aboard.mapIndexed { wagon, load -> load.takeUnless { wagon in off } }
}
