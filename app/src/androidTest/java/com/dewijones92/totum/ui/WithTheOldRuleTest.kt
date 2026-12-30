package com.dewijones92.totum.ui

import android.os.Looper
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class WithTheOldRuleTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun itGoesOnOnTheMainThread() {
        val wentOnOn = AtomicReference<Thread?>()
        compose.setContent {
            LaunchedEffect(Unit) {
                withContext(Dispatchers.Default) { delay(AWAY_MS) }
                wentOnOn.set(Thread.currentThread())
            }
        }
        compose.waitUntil(WAIT_MS) { wentOnOn.get() != null }
        assertEquals(Looper.getMainLooper().thread, wentOnOn.get())
    }

    /** The clock moves without a pause, as the frame went wrong only when it moved at the very moment of the return. */
    @Test
    fun aListThatItShowsFirstIsThereEveryTime() {
        var round by mutableIntStateOf(0)
        val shown = AtomicInteger(-1)
        compose.setContent {
            val now = round
            key(now) {
                val lines by produceState<List<String>?>(null) {
                    value = withContext(Dispatchers.Default) { List(LINES) { "line $it of round $now" } }
                }
                lines?.let { all ->
                    LazyColumn { items(all) { Text(it) } }
                    SideEffect { shown.set(now) }
                }
            }
        }
        repeat(ROUNDS) { wanted ->
            compose.runOnUiThread {
                round = wanted
                Snapshot.sendApplyNotifications()
                val until = System.nanoTime() + A_ROUND_NS
                while (shown.get() != wanted && System.nanoTime() < until) compose.mainClock.advanceTimeByFrame()
            }
            assertEquals("the list of this round", wanted, shown.get())
        }
    }

    private companion object {
        const val AWAY_MS = 50L
        const val WAIT_MS = 10_000L
        const val ROUNDS = 1_000
        const val LINES = 5
        const val A_ROUND_NS = 3_000_000_000L
    }
}
