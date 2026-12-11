package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.FollowedSources
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FollowMarkOnACollaborationAsksWhichTest {
    private val channelUrl = HttpUrl.of("https://www.youtube.com/channel/UCwWhs_6x42TyRM4Wstoq8HA")!!
    private val daily = MediaSource.VideoChannel(SourceId(channelUrl.value), "The Daily Show", channelUrl)
    private val followed = FollowedSources(listOf(daily), emptyList(), signedIn = true)

    private fun item(author: String) = MediaItem(
        id = MediaItemId("abcdefghijk"),
        sourceId = SourceId("ytfeed:SUBSCRIPTIONS"),
        title = "A collaboration",
        publishedAt = null,
        duration = null,
        author = author,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk"),
        sourceUrl = channelUrl,
    )

    private fun rows(ask: ((MediaItem, () -> Unit) -> Unit)?, several: (MediaItem) -> Boolean) =
        RowFollowing(followed, { _, _ -> }).also {
            it.chooseChannel = ask
            it.mayCreditSeveral = several
        }

    @Test
    fun `the mark on a row with several channels asks which one`() {
        val asked = mutableListOf<String>()
        val rows = rows({ item, _ -> asked += item.title }) { it.author?.contains(" and ") == true }

        val mark = rows.markFor(item("The Daily Show and 2 more"), MediaKind.VIDEO)

        val asksWhich = mark!!.asksWhich
        assertNotNull("the mark on a collaboration still subscribes to the first channel only", asksWhich)
        asksWhich!!.invoke {}
        assertEquals(listOf("A collaboration"), asked)
    }

    @Test
    fun `the mark on a one-channel row acts as before`() {
        val rows = rows({ _, _ -> error("asked which channel of a one-channel video") }) { false }

        assertNull(rows.markFor(item("The Daily Show"), MediaKind.VIDEO)!!.asksWhich)
    }

    @Test
    fun `with no chooser wired the mark acts as before`() {
        val rows = rows(null) { true }

        assertNull(rows.markFor(item("The Daily Show and 2 more"), MediaKind.VIDEO)!!.asksWhich)
    }
}
