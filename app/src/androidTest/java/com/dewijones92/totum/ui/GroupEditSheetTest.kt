package com.dewijones92.totum.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.group.FakeSourceGroupStore
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.SourceGroupId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.group.GroupEditSheet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
    private val container = FakeAppContainer(sourceGroupStore = store)

    private fun titles() = runBlocking { store.observeGroups().first().single().sources.map { it.title } }

    private fun show() = compose.setContent {
        val groups by store.observeGroups().collectAsState(listOf(group))
        TotumTheme { GroupEditSheet(container, groups.single(), onDismiss = {}, onDeleted = {}) }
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

    private companion object {
        const val CHANNEL_ID_TAIL = 22
        const val WAIT_MS = 10_000L
    }
}
