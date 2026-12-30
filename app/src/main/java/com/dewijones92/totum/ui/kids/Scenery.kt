@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import kotlin.math.ceil
import kotlin.math.sin

@Composable
internal fun Scenery(
    place: Place,
    air: Air,
    clock: FloatState,
    modifier: Modifier = Modifier,
    travel: Travel = Travel.NONE,
    sand: Boolean = false,
) {
    val land = remember(place, air.night, air.weather, sand) {
        landOf(place, air).let { if (sand) it.copy(near = it.mid) else it }
    }
    val far = when (place) {
        Place.VALLEY -> rememberPicture("🌋")
        Place.SEASIDE -> rememberPicture("⛵")
        Place.MEADOW -> null
    }
    Box(modifier.clipToBounds()) {
        Sky(land, air)
        SkyInMotion(land, air, clock)
        if (air.weather == Weather.RAIN && !air.night) Rainbow()
        FarAway(land, place, far.takeIf { place == Place.VALLEY }, travel)
        if (place == Place.SEASIDE) Boat(far, clock, travel)
        air.firstToPass?.let { Passers(place, it, clock) }
        FurtherOff(land, travel)
        NearBy(land, travel)
        when {
            land.snow != null -> Snowmen(land.snow, travel)
            sand -> Unit
            travel.growsStill -> FlowersAlongTheWay(land, travel)
            else -> Flowers(land, clock, travel)
        }
        Falling(air, clock)
    }
}

internal class Travel(
    private val reach: Float,
    val growsStill: Boolean = false,
    private val farStandsAt: () -> Float? = { null },
    val by: () -> Float,
) {
    val farStands: Boolean get() = farStandsAt() != null

    fun at(share: Float): Float = share * ((if (share < 1f) farStandsAt() else null) ?: by())

    fun beyond(share: Float): Float = reach * share

    companion object {
        val NONE = Travel(reach = 0f) { 0f }
        const val BY_THE_TRIP = 2.4f
    }
}

private fun Modifier.rolling(travel: Travel, share: Float): Modifier = graphicsLayer {
    translationX = travel.at(share) * size.width
}

private fun Modifier.distant(travel: Travel, share: Float): Modifier {
    val painted = if (travel.farStands) {
        testTag(KIDS_FAR_STANDS_TAG).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    } else {
        this
    }
    return painted.rolling(travel, share)
}

@Composable
private fun FarAway(land: Land, place: Place, volcano: ImageBitmap?, travel: Travel) = Spacer(
    Modifier.fillMaxSize().distant(travel, FAR).drawWithCache {
        val ridge = if (place == Place.SEASIDE) SEA else HILLS[0]
        val hills = ridge.pieces(size, travel.beyond(FAR))
        val brush = Brush.verticalGradient(land.far, startY = ridge.top(size))
        val unit = unitOf(size)
        onDrawBehind {
            hills.forEach { drawPath(it, brush) }
            volcano?.let {
                val foot = ridge.heightAt(0.22f) * size.height
                picture(it, Offset(size.width * 0.22f, foot + unit * 0.05f), unit * 0.42f)
            }
        }
    },
)

@Composable
private fun Boat(boat: ImageBitmap?, clock: FloatState, travel: Travel) = Spacer(
    Modifier.fillMaxSize().rolling(travel, FAR).drawBehind {
        val seconds = clock.floatValue
        val unit = unitOf(size)
        val across = (0.3f + seconds * 0.008f) % 1.3f - 0.15f
        val afloat = Offset(across * size.width, size.height * 0.53f + sin(seconds * 1.4f) * unit * 0.006f)
        boat?.let { rotate(sin(seconds) * 3f, afloat) { picture(it, afloat, unit * 0.17f) } }
    },
)

@Composable
private fun FurtherOff(land: Land, travel: Travel) = Spacer(
    Modifier.fillMaxSize().distant(travel, FURTHER).drawWithCache {
        val mid = HILLS[1]
        val beyond = travel.beyond(FURTHER)
        val hills = mid.pieces(size, beyond)
        val brush = Brush.verticalGradient(land.mid, startY = mid.top(size))
        val unit = unitOf(size)
        val more = ceil(beyond).toInt() + 1
        val trees = (-more..more).flatMap { away -> TREES.map { (x, tall) -> x + away to tall } }
            .filter { (x, _) -> x > -beyond - 0.1f && x < 1.1f + beyond }
        onDrawBehind {
            hills.forEach { drawPath(it, brush) }
            trees.forEach { (x, tall) ->
                val foot = Offset(x * size.width, mid.heightAt(x) * size.height + unit * 0.01f)
                tree(foot, tall * unit, land.leaf, land.snow)
            }
        }
    },
)

@Composable
private fun NearBy(land: Land, travel: Travel) = Spacer(
    Modifier.fillMaxSize().rolling(travel, 1f).drawWithCache {
        val hills = NEAR.pieces(size, travel.beyond(1f))
        val brush = Brush.verticalGradient(land.near, startY = NEAR.top(size))
        onDrawBehind { hills.forEach { drawPath(it, brush) } }
    },
)

@Composable
private fun Snowmen(snow: Color, travel: Travel) = AnimatedVisibility(
    visible = travel !== Travel.NONE,
    enter = fadeIn(),
    exit = fadeOut(),
    label = "the snowmen come and go",
) {
    Spacer(
        Modifier.fillMaxSize().rolling(travel, 1f).drawBehind {
            SNOWMEN.forEach { x ->
                snowman(Offset(size.width * x, NEAR.heightAt(x) * size.height), unitOf(size) * 0.31f, snow)
            }
        },
    )
}

@Composable
private fun Flowers(land: Land, clock: FloatState, travel: Travel) = Spacer(
    Modifier.fillMaxSize().graphicsLayer().drawBehind {
        val seconds = clock.floatValue
        val unit = unitOf(size)
        val gone = travel.by()
        repeat(FLOWERS) { nth ->
            val grows = (nth * 37 % 100) / 100f
            val seen = (grows + gone + MARGIN).mod(1f + 2 * MARGIN) - MARGIN
            val foot = NEAR.heightAt(seen - gone) + 0.03f + 0.035f * (nth % 3)
            flower(
                at = Offset(seen * size.width, foot * size.height),
                tall = unit * 0.026f,
                petal = land.petals[nth % land.petals.size],
                sway = sin(seconds * 1.4f + nth) * 7f,
            )
        }
    },
)

@Composable
private fun FlowersAlongTheWay(land: Land, travel: Travel) = Spacer(
    Modifier.fillMaxSize().rolling(travel, 1f).drawBehind {
        for (screen in 0..ceil(travel.beyond(1f)).toInt()) {
            repeat(FLOWERS) { nth ->
                val grows = (nth * 37 % 100) / 100f - screen * (1f + 2 * MARGIN)
                val foot = NEAR.heightAt(grows) + 0.03f + 0.035f * (nth % 3)
                flower(
                    at = Offset(grows * size.width, foot * size.height),
                    tall = unitOf(size) * 0.026f,
                    petal = land.petals[nth % land.petals.size],
                    sway = 7f * sin(nth.toFloat()),
                )
            }
        }
    },
)

private val HILLS = listOf(
    Ridge(level = 0.5f, swell = 0.03f, waves = 2.2f, phase = 0.4f),
    Ridge(level = 0.59f, swell = 0.035f, waves = 1.6f, phase = 2.1f),
)
internal val NEAR = Ridge(level = 0.74f, swell = 0.025f, waves = 1.9f, phase = 0.9f)
internal const val KIDS_FAR_STANDS_TAG = "kids-far-stands"
internal const val FAR = 0.15f
private const val FURTHER = 0.45f
private val SEA = Ridge(level = 0.47f, swell = 0f, waves = 1f, phase = 0f)
private val TREES = listOf(0.1f to 0.24f, 0.27f to 0.18f, 0.9f to 0.27f, 0.74f to 0.18f)
private val SNOWMEN = listOf(0.84f, -0.7f)
private const val FLOWERS = 11
private const val MARGIN = 0.04f
