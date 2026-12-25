package com.dewijones92.totum.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.inbox.InMemoryNewFromPhones
import com.dewijones92.totum.data.inbox.InboxAnswer
import com.dewijones92.totum.data.inbox.InboxPhone
import com.dewijones92.totum.data.inbox.InboxSend
import com.dewijones92.totum.data.inbox.NewFromPhones
import com.dewijones92.totum.data.inbox.PhoneInboxApi
import com.dewijones92.totum.data.inbox.PhoneInboxSync
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.inbox.PhoneInboxHub
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.inbox.PhoneSendAsk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SendToPhonePickerTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val me = Requester("phone-a", "Phone A")

    private val api = object : PhoneInboxApi {
        override suspend fun poll(me: Requester): HomeAnswer<InboxAnswer> = HomeAnswer.Ok(
            InboxAnswer(phones = listOf(InboxPhone("phone-b", "Phone B", System.currentTimeMillis()))),
        )

        override suspend fun send(send: InboxSend): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)

        override suspend fun ack(me: Requester, ids: List<String>): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)
    }

    private fun askToSend(count: Int) {
        val received = NewFromPhones(InMemoryNewFromPhones())
        val hub = PhoneInboxHub(
            received,
            PhoneInboxSync({ api }, { me }, received),
            { error("nothing is sent in this test") },
            { me },
            Operations(),
        )
        val container = object : AppContainer by FakeAppContainer() {
            override val phoneInbox: PhoneInboxHub = hub
        }
        compose.setContent { TotumTheme { PhoneSendAsk(container) } }
        compose.waitForIdle()
        val items = (1..count).map {
            MediaItem(MediaItemId("v$it"), SourceId("src"), "Item $it", publishedAt = null, duration = null)
                .asPlayable()
        }
        hub.ask("My long list", items)
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("send-to-phone-b").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun onlyFirst(asked: Int) = context.getString(R.string.send_only_first, 100, asked)

    @Test
    fun aListLongerThanOneSendSaysSoBeforeAPhoneIsChosen() {
        askToSend(250)

        compose.onNodeWithText(onlyFirst(250)).assertIsDisplayed()
        compose.onNodeWithTag("send-to-phone-b").assertIsDisplayed()
        TestShots.take("send-to-phone-long-list")
    }

    @Test
    fun aListThatFitsInOneSendHasNoSuchLine() {
        askToSend(100)

        assertEquals(0, compose.onAllNodesWithText(onlyFirst(100)).fetchSemanticsNodes().size)
    }
}
