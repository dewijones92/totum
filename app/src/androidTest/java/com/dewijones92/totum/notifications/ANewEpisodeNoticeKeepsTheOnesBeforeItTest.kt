package com.dewijones92.totum.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.content.SourceUpdate
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.live.LiveNoticeLabels
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.video.LiveStates
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ANewEpisodeNoticeKeepsTheOnesBeforeItTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifier = NewContentNotifier(
        context,
        { AppPreferences.Settings() },
        LiveNoticeLabels(context, LiveStates()),
    )
    private val first = show("notice-test-first")
    private val second = show("notice-test-second")

    @Before
    fun startClean() = clearAll()

    @After
    fun clearAll() {
        val compat = NotificationManagerCompat.from(context)
        listOf(first, second).forEach { compat.clear(NewContentNotifier.keyOf(it)) }
        compat.cancel(NewContentNotifier.SUMMARY_ID)
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < deadline && listOf(first, second).any { posted(it) != null }) {
            Thread.sleep(POLL_MS)
        }
    }

    @Test
    fun aLaterCheckAddsToAnUnreadNoticeAndLeavesTheOtherShowsAlone() {
        assertTrue(notifier.notify(listOf(update(first, "one", "two"))))
        assertNotNull(waitFor(first) { count(it) == 2 })

        assertTrue(notifier.notify(listOf(update(second, "other"))))
        assertNotNull(waitFor(second) { count(it) == 1 })
        assertEquals("the first show's notice is still there", 2, posted(first)?.let(::count))

        assertTrue(notifier.notify(listOf(update(first, "three"))))
        val both = waitFor(first) { count(it) == 3 }
        assertNotNull("both lots are covered", both)
        assertEquals(listOf("three", "one", "two"), lines(both!!))
    }

    private fun show(id: String) = MediaSource.PodcastFeed(SourceId(id), id, HttpUrl.of("https://example.com/$id.xml"))

    private fun update(source: MediaSource, vararg titles: String) = SourceUpdate(
        source,
        titles.map { title ->
            MediaItem(
                MediaItemId("${source.id.value}-$title"),
                source.id,
                title,
                publishedAt = null,
                duration = null,
            )
        },
    )

    private fun count(notification: Notification) = NewContentNotice.from(notification.extras)?.count

    private fun lines(notification: Notification) =
        notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().map { it.toString() }

    private fun posted(source: MediaSource): Notification? {
        val key = NewContentNotifier.keyOf(source)
        return manager.activeNotifications.firstOrNull { it.id == key.id && it.tag == key.tag }?.notification
    }

    private fun waitFor(source: MediaSource, until: (Notification) -> Boolean): Notification? {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            posted(source)?.takeIf(until)?.let { return it }
            Thread.sleep(POLL_MS)
        }
        return null
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 100L
    }
}
