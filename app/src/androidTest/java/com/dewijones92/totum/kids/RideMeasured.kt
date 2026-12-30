package com.dewijones92.totum.kids

import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_RIDE_TAG
import com.dewijones92.totum.ui.kids.KIDS_SCENE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(Parameterized::class)
class RideMeasured(private val case: String) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val games = KidsGamesShown(compose)
    private val whole = CopyOnWriteArrayList<Long>()
    private val ours = CopyOnWriteArrayList<Long>()
    private val steps = CopyOnWriteArrayList<Long>()

    private val stop = Stop.valueOf(case.substringAfter('-').substringBefore('-'))
    private val nth = case.substringAfterLast('-').toInt()
    private val kind = case.substringBefore('-')
    private val fine = case == "filmtablet-PATCH-0"

    private fun List<Long>.at(share: Double) = this[(size * share).toInt().coerceAtMost(size - 1)] / 1000 / 1000.0

    private fun told(what: String) {
        val all = whole.sorted()
        val main = ours.sorted()
        whole.clear()
        ours.clear()
        val step = steps.sorted()
        steps.clear()
        if (all.isEmpty()) return Unit.also { Log.i("SMOOTH", "$case $what no frames") }
        val late = all.count { it > 34_000_000L } * 100 / all.size
        Log.i(
            "SMOOTH",
            "$case $what frames=${all.size} whole50=${all.at(0.5)} whole90=${all.at(0.9)} " +
                "main50=${main.at(0.5)} main90=${main.at(0.9)} step50=${step.at(0.5)} step90=${step.at(0.9)} late=$late%",
        )
    }

    private fun frames(many: Int) = repeat(many) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val from = System.nanoTime()
            compose.mainClock.advanceTimeByFrame()
            steps += System.nanoTime() - from
        }
        compose.waitForIdle()
        Thread.sleep(PAUSE)
    }

    private fun comesTo(isSo: () -> Boolean) {
        var frames = 0
        while (!isSo() && frames++ < 900) compose.mainClock.advanceTimeByFrame()
    }

    private fun opened(rides: Boolean, wide: Int, high: Int) {
        val before = Stop.entries.filter { it < stop }.toSet()
        games.known = 0
        games.showTheVoyage(
            Voyage(train = stop, stickers = before, rides = nth, ride = nth % 4),
            widthDp = wide,
            heightDp = high,
            rides = rides,
        )
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(500)
        games.touch(KIDS_STOP_TAG + stop.name.lowercase())
    }

    private fun counted(measure: () -> Unit) {
        val thread = HandlerThread("frames").also { it.start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
            whole += m.getMetric(FrameMetrics.TOTAL_DURATION)
            ours += listOf(
                FrameMetrics.ANIMATION_DURATION,
                FrameMetrics.LAYOUT_MEASURE_DURATION,
                FrameMetrics.DRAW_DURATION,
            ).sumOf { m.getMetric(it) }
        }
        compose.runOnUiThread {
            compose.activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
        }
        measure()
        compose.runOnUiThread { compose.activity.window.removeOnFrameMetricsAvailableListener(listener) }
        thread.quitSafely()
    }

    private fun held(down: Boolean) = compose.onNodeWithTag(KIDS_RIDE_TAG).performTouchInput {
        if (down) down(center) else up()
    }

    private fun films(wide: Int, high: Int) {
        opened(rides = true, wide, high)
        var shot = 0
        val began = compose.mainClock.currentTime
        while (!games.stillThere(KIDS_SCENE_TAG) && shot < if (fine) 300 else 160) {
            compose.mainClock.advanceTimeBy(if (fine) EVERY / 2 else EVERY)
            val now = compose.mainClock.currentTime - began
            if (kind.startsWith("film") && games.stillThere(KIDS_RIDE_TAG) && shot % (if (fine) 12 else 6) == 5) {
                compose.onNodeWithTag(KIDS_RIDE_TAG).performTouchInput { down(center); up() }
            }
            TestShots.take("$case-${"%03d".format(shot)}")
            if (shot % 10 == 0) Log.i("SMOOTH", "$case picture $shot at $now")
            shot++
            if (!games.stillThere(KIDS_RIDE_TAG) && now > 4_000 && shot > 20) break
        }
    }

    @Test
    fun howSmooth() = games.withAnimations(on = true) {
        when (kind) {
            "still" -> {
                opened(rides = false, 1280, 800)
                comesTo { games.stillThere(KIDS_HOME_TAG) }
                frames(30)
                counted { repeat(3) { frames(150); told("place $it") } }
            }
            "ride" -> {
                opened(rides = true, 1280, 800)
                comesTo { games.stillThere(KIDS_RIDE_TAG) }
                frames(20)
                held(down = true)
                counted {
                    var part = 0
                    while (games.stillThere(KIDS_RIDE_TAG) && part < 14) {
                        frames(100)
                        told("part ${part++}")
                    }
                }
            }
            "filmtablet" -> films(1280, 800)
            "filmphone" -> films(360, 800)
            "filmsideways" -> films(800, 360)
        }
    }

    companion object {
        private const val PAUSE = 10L
        private const val EVERY = 250L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases() = listOf(
            "still-FLIGHT-9",
            "still-FLIGHT-0",
            "ride-PATCH-0",
            "ride-BONES-1",
            "ride-BOATS-2",
            "ride-LANTERNS-3",
            "still-FLIGHT-1",
            "filmtablet-PATCH-0",
            "filmtablet-BONES-1",
            "filmtablet-BOATS-2",
            "filmphone-PATCH-3",
            "filmsideways-GUITAR-4",
        )
    }
}
