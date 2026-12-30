package com.dewijones92.totum.ui.settings

import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.notifications.NoticeRefusal
import com.dewijones92.totum.notifications.noticeRefusal
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ASwitchSaysWhenAndroidRefusesItTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = InMemoryAppPreferences()

    private fun show(refusal: NoticeRefusal?) = compose.setContent {
        val settings by prefs.settings.collectAsState()
        TotumTheme { Column(Modifier.systemBarsPadding()) { AlertSwitches(settings, prefs) { refusal } } }
    }

    @Test
    fun aRefusalIsSaidWithAWayToAndroidUntilBothSwitchesAreOff() {
        show(NoticeRefusal.ALL_OF_THEM)
        compose.onNodeWithTag(ALERTS_REFUSED_TAG).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.alerts_refused_all)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.alerts_refused_allow)).assertIsDisplayed()
        TestShots.take("alerts-refused")

        prefs.setYouTubeUploadAlerts(false)
        compose.onNodeWithTag(ALERTS_REFUSED_TAG).assertIsDisplayed()
        prefs.setPodcastEpisodeAlerts(false)
        compose.onNodeWithTag(ALERTS_REFUSED_TAG).assertDoesNotExist()
    }

    @Test
    fun nothingIsSaidWhereAndroidLetsThemThrough() {
        show(null)
        compose.onNodeWithText(context.getString(R.string.settings_youtube_alerts)).assertIsDisplayed()
        compose.onNodeWithTag(ALERTS_REFUSED_TAG).assertDoesNotExist()
    }

    @Test
    fun aKindSwitchedOffInAndroidIsReadAsRefused() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val off = NotificationChannel(OFF, "Made up for a test", NotificationManager.IMPORTANCE_NONE)
        manager.createNotificationChannel(off)
        try {
            assertEquals(NoticeRefusal.THIS_KIND, context.noticeRefusal(OFF))
            assertNull("never posted yet", context.noticeRefusal("made-up-and-not-there"))
        } finally {
            manager.deleteNotificationChannel(OFF)
        }
    }

    private companion object {
        const val OFF = "made-up-switched-off"
    }
}
