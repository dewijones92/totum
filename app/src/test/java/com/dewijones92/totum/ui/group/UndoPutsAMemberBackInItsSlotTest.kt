package com.dewijones92.totum.ui.group

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.group.FakeSourceGroupStore
import com.dewijones92.totum.data.group.SourceGroupStore
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.SourceGroupId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoPutsAMemberBackInItsSlotTest {

    private fun channel(title: String) =
        MediaSource.VideoChannel(SourceId(title), title, HttpUrl.of("https://www.youtube.com/channel/$title"))

    private val group =
        SourceGroup(SourceGroupId("g"), "Travel", listOf(channel("first"), channel("middle"), channel("last")))
    private val store = FakeSourceGroupStore(listOf(group))
    private val withdrawn = mutableListOf<String>()
    private val actions = GroupActions(store) { about, _ -> withdrawn += about }

    private suspend fun titles() = store.observeGroups().first().single().sources.map { it.title }

    @Test
    fun `a channel taken out and put back stands where it stood`() = runTest {
        val slot = checkNotNull(actions.remove(group, group.sources[1]))
        assertEquals(listOf("first", "last"), titles())

        actions.putBack(group, group.sources[1], slot)

        assertEquals(listOf("first", "middle", "last"), titles())
    }

    @Test
    fun `a channel that is not in the group leaves no slot to go back to`() = runTest {
        assertNull(actions.remove(group, channel("stranger")))
        assertEquals(listOf("first", "middle", "last"), titles())
    }

    @Test
    fun `a group that is deleted takes back the Undos about it, and no other's`() = runTest {
        actions.delete(group)

        assertEquals(emptyList<SourceGroup>(), store.observeGroups().first())
        assertEquals(listOf(group.offersAbout), withdrawn)
        assertNotEquals(group.offersAbout, group.copy(id = SourceGroupId("another")).offersAbout)
    }

    @Test
    fun `a delete that failed leaves the Undo`() = runTest {
        val stuck = object : SourceGroupStore by store {
            override suspend fun delete(id: SourceGroupId): Unit = error("the disk is full")
        }

        val failed = runCatching { GroupActions(stuck) { about, _ -> withdrawn += about }.delete(group) }

        assertTrue(failed.isFailure)
        assertTrue(withdrawn.isEmpty())
    }
}
