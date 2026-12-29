package com.dewijones92.totum.pins

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.parts.HomeIconActivity
import com.dewijones92.totum.support.ActivityWatch
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.RangedMediaServer
import com.dewijones92.totum.support.SilentWav
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class OnlyTotumsOwnIconsStartSomethingTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container = (context as TotumApplication).container
    private val shortcuts = HomeScreenShortcuts(context)
    private val mainPages = ActivityWatch(MainActivity::class.java)
    private val sound = RangedMediaServer(SilentWav.bytes(seconds = 60))
    private val episode = Pin.of(
        PlayableItem(
            item = MediaItem(
                id = MediaItemId("made-up-pinned-episode-${System.nanoTime()}"),
                sourceId = SourceId("test"),
                title = TITLE,
                publishedAt = null,
                duration = null,
                thumbnailUrl = null,
                mediaUrl = HttpUrl.of(sound.url()),
            ),
            handle = PlayHandle.Podcast(),
        ),
    )

    private val plays get() = container.playbackController.state.value?.title == TITLE
    private val told get() = container.teller.showing.value?.message?.words

    @Before
    fun totumIsOpenWithAPin() {
        (context as Application).registerActivityLifecycleCallbacks(mainPages)
        PhoneInHand.wake()
        container.pinStore.pin(episode)
        container.teller.forget()
        context.startActivity(MainActivity.intent(context, openPlayer = false))
        assertTrue("Totum did not open", PhoneInHand.eventually(OPENS_IN_MS) { mainPages.inFront })
    }

    @After
    fun unpin() {
        container.kidLock.unlock("the test is over")
        container.pinStore.unpin(episode.key)
        container.teller.forget()
        ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(OLD_ICON))
        PhoneInHand.shell("input keyevent KEYCODE_HOME")
        (context as Application).unregisterActivityLifecycleCallbacks(mainPages)
        sound.close()
    }

    @Test
    fun aLinkFromAnotherAppStartsAndLocksNothingAndSaysWhy() {
        val link = HomeScreenShortcuts.deepLink(episode.key, lockOnOpen = true)
        PhoneInHand.shell("am start -a android.intent.action.VIEW -n ${context.packageName}/.MainActivity -d $link")
        val why = context.getString(R.string.pin_icon_old)
        assertTrue("it said \"$told\"", PhoneInHand.eventually(OPENS_IN_MS) { told == why })
        assertFalse("another app started it", PhoneInHand.eventually(A_MOMENT_MS) { plays })
        assertFalse("another app locked the phone", container.kidLock.locked.value)
    }

    @Test
    fun totumsOwnIconPlaysAtOnce() {
        context.startActivity(HomeIconActivity.intent(context, HomeScreenShortcuts.deepLink(episode.key)))
        assertTrue("it does not play; Totum said \"$told\"", PhoneInHand.eventually(OPENS_IN_MS) { plays })
    }

    @Test
    fun theIconOfAPinThatIsGoneSaysSo() {
        context.startActivity(HomeIconActivity.intent(context, HomeScreenShortcuts.deepLink("item:never-pinned")))
        val gone = context.getString(R.string.pin_gone)
        assertTrue("it said \"$told\"", PhoneInHand.eventually(OPENS_IN_MS) { told == gone })
    }

    private fun anIconOfTheVersionBefore(lock: Boolean) {
        val link = HomeScreenShortcuts.deepLink(episode.key, lockOnOpen = lock)
        val opens = Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        ShortcutManagerCompat.pushDynamicShortcut(
            context,
            ShortcutInfoCompat.Builder(context, OLD_ICON).setShortLabel(OLD_LABEL).setIntent(opens).build(),
        )
    }

    private fun thatIcon() = ShortcutManagerCompat.getDynamicShortcuts(context).single { it.id == OLD_ICON }

    private fun tapped(icon: ShortcutInfoCompat) =
        context.startActivity(Intent(icon.intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    @Test
    fun anIconOfTheVersionBeforeIsMovedKeepsItsNameAndPlaysAndLocksWhenTapped() {
        anIconOfTheVersionBefore(lock = true)
        val link = thatIcon().intent.data
        assertEquals(setOf(episode.key), moveOldIcons())
        val now = thatIcon()
        assertEquals(HomeIconActivity::class.java.name, now.intent.component?.className)
        assertEquals(link, now.intent.data)
        assertEquals(OLD_LABEL, now.shortLabel.toString())
        assertEquals("moved a second time", emptySet<String>(), moveOldIcons())

        tapped(now)
        assertTrue("it does not play; Totum said \"$told\"", PhoneInHand.eventually(OPENS_IN_MS) { plays })
        assertTrue("it did not lock", PhoneInHand.eventually(OPENS_IN_MS) { container.kidLock.locked.value })
    }

    @Test
    fun anIconOfTheVersionBeforeWithoutALockPlaysAndLocksNothing() {
        anIconOfTheVersionBefore(lock = false)
        moveOldIcons()
        tapped(thatIcon())
        assertTrue("it does not play; Totum said \"$told\"", PhoneInHand.eventually(OPENS_IN_MS) { plays })
        assertFalse("it locked the phone", container.kidLock.locked.value)
    }

    @Test
    fun anOldIconTappedAsItIsMovedIsToldToTapOnceMore() {
        anIconOfTheVersionBefore(lock = true)
        val asItWas = thatIcon()
        val totums = checkNotNull(container.homeScreenShortcuts)
        val moved = runBlocking { totums.moveOldIcons("Totum started", ShortcutManagerCompat.FLAG_MATCH_DYNAMIC) }
        assertEquals(setOf(episode.key), moved)
        tapped(asItWas)
        val renewed = context.getString(R.string.pin_icon_renewed)
        assertTrue("it said \"$told\"", PhoneInHand.eventually(OPENS_IN_MS) { told == renewed })
        assertFalse("it started", plays)
    }

    @Test
    fun theOldWayInOfTheTreatAsksForNone() {
        Breadcrumbs.clear()
        PhoneInHand.shell("am start -a com.dewijones92.totum.TREAT -n ${context.packageName}/.MainActivity")
        val asked = PhoneInHand.eventually(A_MOMENT_MS) { Breadcrumbs.snapshot().any { it.tag == "treat" } }
        assertFalse("another app asked for a Treat", asked)
    }

    private fun moveOldIcons() =
        runBlocking { shortcuts.moveOldIcons("a test", ShortcutManagerCompat.FLAG_MATCH_DYNAMIC) }

    @Test
    fun theTreatOfTheAppsOwnIconGoesThroughTheClosedDoor() {
        val treat = context.getSystemService(ShortcutManager::class.java).manifestShortcuts.single { it.id == "treat" }
        assertEquals(HomeIconActivity::class.java.name, treat.intent?.component?.className)
        assertEquals("totum://part/treat", treat.intent?.dataString)
    }

    private companion object {
        const val TITLE = "A made-up pinned episode"
        const val OLD_ICON = "an-icon-of-the-version-before"
        const val OLD_LABEL = "👶 A made-up icon"
        const val OPENS_IN_MS = 20_000L
        const val A_MOMENT_MS = 3_000L
    }
}
