package com.dewijones92.totum.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.podcasts.AddPodcastDialog
import com.dewijones92.totum.ui.podcasts.PodcastsViewModel
import com.dewijones92.totum.ui.videos.AddChannelDialog
import com.dewijones92.totum.ui.videos.VideosViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AddByAddressDialogTest {

    @get:Rule
    val compose = createComposeRule()

    private val asked = mutableListOf<String>()
    private var closed = 0

    private fun text(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun show(dialog: @Composable () -> Unit) = compose.setContent { TotumTheme(darkTheme = false) { dialog() } }

    private fun type(address: String) = compose.onNode(hasSetTextAction()).performTextInput(address)

    @Test
    fun theDoneKeyAsksForAPodcastAsTheButtonDoesAndNotTwice() {
        var state by mutableStateOf<PodcastsViewModel.Subscribing>(PodcastsViewModel.Subscribing.Idle)
        show { AddPodcastDialog(state, onSubscribe = { asked += it }, onDismiss = { closed++ }) }
        type("https://example.com/feed.xml")
        TestShots.take("add-podcast-dialog")

        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf("https://example.com/feed.xml"), asked)

        compose.runOnIdle { state = PodcastsViewModel.Subscribing.InProgress }
        compose.onNodeWithText(text(R.string.subscribe)).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals("asked again while the first was under way", 1, asked.size)

        compose.runOnIdle { state = PodcastsViewModel.Subscribing.Done }
        compose.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun aChannelIsAskedForInTheSameWindowWhichSaysWhyItCouldNot() {
        var state by mutableStateOf<VideosViewModel.Subscribing>(VideosViewModel.Subscribing.Idle)
        show { AddChannelDialog(state, onSubscribe = { asked += it }, onDismiss = { closed++ }) }
        type("https://example.com/@somebody")
        compose.onNodeWithText(text(R.string.subscribe)).performClick()
        assertEquals(listOf("https://example.com/@somebody"), asked)

        compose.runOnIdle { state = VideosViewModel.Subscribing.Error.NotAChannel }
        compose.onNodeWithText(text(R.string.error_not_a_channel)).assertIsDisplayed()
        TestShots.take("add-channel-dialog-says-why")
        assertEquals(0, closed)
    }
}
