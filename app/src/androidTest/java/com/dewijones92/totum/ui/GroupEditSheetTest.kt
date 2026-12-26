package com.dewijones92.totum.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.group.FakeSourceGroupStore
import com.dewijones92.totum.data.search.fake.InMemorySearchHistoryStore
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.SourceGroupId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.subscriptions.SubscribedChannel
import com.dewijones92.totum.innertube.subscriptions.SubscriptionsResult
import com.dewijones92.totum.innertube.subscriptions.fake.FakeYouTubeSubscriptions
import com.dewijones92.totum.tell.MessagePlace
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LocalRecentSearches
import com.dewijones92.totum.ui.common.RECENT_SEARCH_TAG
import com.dewijones92.totum.ui.group.GroupEditSheet
import com.dewijones92.totum.video.AccountSubscriptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GroupEditSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun channel(title: String): MediaSource.VideoChannel {
        val url = "https://www.youtube.com/channel/UC${title.replace(' ', '_').padEnd(CHANNEL_ID_TAIL, '0')}"
        return MediaSource.VideoChannel(SourceId(url), title, HttpUrl.of(url))
    }

    private val group = SourceGroup(
        SourceGroupId("g"),
        "Travel",
        listOf(channel("First channel"), channel("Middle channel"), channel("Last channel")),
    )
    private val store = FakeSourceGroupStore(listOf(group))
    private val account = YouTubeAccount(
        FakeYouTubeAuth(),
        InMemoryTokenStore(OAuthTokens(AccessToken("at"), RefreshToken("rt"), FAR_FUTURE)),
    )
    private val followed = FakeYouTubeSubscriptions(
        result = SubscriptionsResult.Success(
            listOf("Slow Trains", "Cold Harbours").map {
                SubscribedChannel(it, it, channel(it).channelUrl, avatarUrl = null)
            },
        ),
    )
    private val container = FakeAppContainer(
        sourceGroupStore = store,
        youTubeAccount = account,
        accountSubscriptions = AccountSubscriptions(
            followed,
            FakeYouTubeActions(),
            account,
            CoroutineScope(SupervisorJob()),
        ),
    )
    private val searches = InMemorySearchHistoryStore(listOf("slow trains"))

    private fun titles() = runBlocking { store.observeGroups().first().single().sources.map { it.title } }

    private fun show() = compose.setContent {
        val groups by store.observeGroups().collectAsState(listOf(group))
        CompositionLocalProvider(LocalRecentSearches provides { searches }) {
            TotumTheme { groups.singleOrNull()?.let { GroupEditSheet(container, it, onDismiss = {}, onDeleted = {}) } }
        }
    }

    @Test
    fun undoPutsAnUntickedChannelBackWhereItStood() {
        show()
        compose.waitForNode(hasTestTag("group-member-Middle channel"), WAIT_MS)

        compose.onNodeWithTag("group-member-Middle channel").performClick()
        compose.waitUntil(WAIT_MS) { titles() == listOf("First channel", "Last channel") }
        val undo = context.getString(R.string.undo)
        compose.waitForNode(hasText(undo), WAIT_MS)
        compose.onNodeWithText(undo).performClick()

        compose.waitUntil(WAIT_MS) { titles() == listOf("First channel", "Middle channel", "Last channel") }
        compose.waitForNode(hasTestTag("group-member-Middle channel"), WAIT_MS)
    }

    @Test
    fun aDeletedGroupTakesTheUndoOfItsRemovedChannelWithIt() {
        show()
        compose.waitForNode(hasTestTag("group-member-Middle channel"), WAIT_MS)
        compose.onNodeWithTag("group-member-Middle channel").performClick()
        compose.waitForNode(hasText(context.getString(R.string.undo)), WAIT_MS)

        compose.onNodeWithTag("group-delete").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForNode(hasTestTag("group-delete-confirm"), WAIT_MS)
        compose.onNodeWithTag("group-delete-confirm").performClick()
        compose.waitUntil(WAIT_MS) { runBlocking { store.observeGroups().first().isEmpty() } }
        compose.waitForIdle()

        // An offer that still waited would come to the next page, and stay for four seconds at the least.
        val nextPage = MessagePlace()
        container.teller.enter(nextPage)
        container.teller.focus(nextPage, true)
        compose.waitUntil(LESS_THAN_AN_OFFER_MS) { container.teller.showing.value == null }
    }

    @Test
    fun theChannelSearchOffersItsRecentSearchesAndATapFindsTheChannelAgain() {
        container.accountSubscriptions.refresh(force = true)
        show()
        compose.waitForNode(hasTestTag(RECENT_SEARCH_TAG), WAIT_MS)
        TestShots.take("group-add-channel-recent-searches")

        compose.onNodeWithTag(RECENT_SEARCH_TAG).performClick()

        compose.waitForNode(hasTestTag("group-member-Slow Trains"), WAIT_MS)
        TestShots.take("group-add-channel-found")
    }

    @Test
    fun aChannelSearchSentFromTheKeyboardIsRemembered() {
        show()
        compose.waitForNode(hasTestTag("group-find-channel"), WAIT_MS)

        compose.onNodeWithTag("group-find-channel").performTextInput("cold harbours")
        compose.onNodeWithTag("group-find-channel").performImeAction()

        compose.waitUntil(WAIT_MS) { runBlocking { searches.recent().first() }.size == 2 }
        assertEquals(listOf("cold harbours", "slow trains"), runBlocking { searches.recent().first() })
    }

    private companion object {
        const val FAR_FUTURE = 4_000_000_000L
        const val CHANNEL_ID_TAIL = 22
        const val WAIT_MS = 10_000L
        const val LESS_THAN_AN_OFFER_MS = 1_000L
    }
}
