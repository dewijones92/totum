package com.dewijones92.totum.kidlock

import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.PhoneInHand.eventually
import com.dewijones92.totum.ui.TestShots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class TheGamesSayWhenThePhoneIsNotPinnedTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container = (context as TotumApplication).container
    private val lock = container.kidLock
    private val message = context.getString(R.string.kid_lock_pinning_off)
    private val timesSaid = AtomicInteger()
    private lateinit var main: ActivityScenario<MainActivity>

    @Before
    fun openTheApp() {
        PhoneInHand.wake()
        instrumentation.uiAutomation.setOnAccessibilityEventListener { event ->
            val shown = event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
            if (shown && event.text.any { it.toString() == message }) timesSaid.incrementAndGet()
        }
        main = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tidy() {
        instrumentation.uiAutomation.setOnAccessibilityEventListener(null)
        lock.unlock("test")
        PhoneInHand.leaveThePin()
        PhoneInHand.shell("settings put system font_scale 1.0")
        main.close()
    }

    @Test
    fun whenAndroidsQuestionIsDeclinedTheGamesSayOnceThatThePhoneIsNotPinnedAndTheIconLetsYouOut() {
        startAndDecline()
        TestShots.take("kids-not-pinned")
        assertFalse(PhoneInHand.pinned)
        assertEquals(LockedOver.GAMES, lock.over.value)

        bringUpTheIconAndHoldIt()
        assertTrue("the icon did not let go", eventually { !lock.locked.value })
        assertEquals("it was said more than once", 1, timesSaid.get())
    }

    @Test
    fun withTheLargestLettersItIsSaidTooAndTheWayOutComesFirst() {
        PhoneInHand.shell("settings put system font_scale 2.0")
        assertTrue(message, message.startsWith("📌 Tap, hold 🔓 3s to leave."))
        startAndDecline()
        TestShots.take("kids-not-pinned-largest-letters")
    }

    private fun startAndDecline() {
        instrumentation.runOnMainSync { container.kidsCorner.start("test") }
        val declined = eventually {
            PhoneInHand.whereOnTheScreen(ANDROIDS_NO)?.let {
                PhoneInHand.touch(it)
                true
            } ?: false
        }
        assertTrue("Android did not ask about pinning", declined)

        assertTrue("nothing said that the phone is not pinned", eventually(SAID_WITHIN_MS) { timesSaid.get() > 0 })
    }

    private fun bringUpTheIconAndHoldIt() {
        val dp = context.resources.displayMetrics.density
        PhoneInHand.touch(FREE_X_DP * dp, FREE_Y_DP * dp)
        var icon: Rect? = null
        assertTrue(
            "a touch brought no icon",
            eventually {
                icon = PhoneInHand.whereIsTheOneDescribedAs(context.getString(R.string.unlock_icon))
                icon != null
            },
        )
        TestShots.take("kids-not-pinned-icon")
        val at = icon?.run { "${centerX()} ${centerY()}" }
        PhoneInHand.shell("input swipe $at $at $HOLD_MS")
    }

    private companion object {
        const val ANDROIDS_NO = "No thanks"
        const val SAID_WITHIN_MS = 60_000L
        const val FREE_X_DP = 36f
        const val FREE_Y_DP = 54f
        const val HOLD_MS = 4_000
    }
}
