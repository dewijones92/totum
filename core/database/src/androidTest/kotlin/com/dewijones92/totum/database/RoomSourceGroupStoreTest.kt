package com.dewijones92.totum.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Groups of sources, against the real database rather than a fake.
 *
 * The cascade matters and SQLite does not enforce `ON DELETE CASCADE` unless asked, so a
 * deleted group leaving its memberships behind is exactly the kind of thing a fake store
 * would happily pretend was fine.
 */
class RoomSourceGroupStoreTest {

    private lateinit var database: TotumDatabase
    private lateinit var store: RoomSourceGroupStore

    private val channel = MediaSource.VideoChannel(
        SourceId("https://www.youtube.com/channel/UCaaa"),
        "A channel",
        HttpUrl.of("https://www.youtube.com/channel/UCaaa"),
    )
    private val podcast = MediaSource.PodcastFeed(
        SourceId("https://example.com/feed.xml"),
        "A podcast",
        HttpUrl.of("https://example.com/feed.xml"),
    )

    private val third = MediaSource.VideoChannel(
        SourceId("https://www.youtube.com/channel/UCccc"),
        "Another channel",
        HttpUrl.of("https://www.youtube.com/channel/UCccc"),
    )

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            TotumDatabase::class.java,
        ).build()
        store = RoomSourceGroupStore(database.sourceGroupDao())
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `a new group starts empty and is observed`() = runTest {
        store.create("Politics")

        val groups = store.observeGroups().first()

        assertEquals(1, groups.size)
        assertEquals("Politics", groups.single().name)
        assertEquals(emptyList<MediaSource>(), groups.single().sources)
    }

    @Test
    fun `toggling adds then removes and says which it did`() = runTest {
        val id = store.create("Politics")

        assertTrue("first toggle should add", store.toggleMember(id, channel))
        assertEquals(listOf(channel), store.observeGroups().first().single().sources)

        assertFalse("second toggle should remove", store.toggleMember(id, channel))
        assertEquals(emptyList<MediaSource>(), store.observeGroups().first().single().sources)
    }

    @Test
    fun `a group holds both pillars because it is a group of sources`() = runTest {
        val id = store.create("Mixed")
        store.toggleMember(id, channel)
        store.toggleMember(id, podcast)

        assertEquals(listOf(channel, podcast), store.observeGroups().first().single().sources)
    }

    @Test
    fun `memberships of two groups do not leak into each other`() = runTest {
        val politics = store.create("Politics")
        val tech = store.create("Tech")
        store.toggleMember(politics, channel)

        val groups = store.observeGroups().first().associateBy { it.name }

        assertEquals(listOf(channel), groups.getValue("Politics").sources)
        assertEquals(emptyList<MediaSource>(), groups.getValue("Tech").sources)
        assertEquals(tech, groups.getValue("Tech").id)
    }

    @Test
    fun `deleting a group takes its memberships with it`() = runTest {
        val id = store.create("Politics")
        store.toggleMember(id, channel)

        store.delete(id)

        assertEquals(emptyList<Any>(), store.observeGroups().first())
        // Directly, because an orphaned membership is invisible through the store: it would
        // only surface later, attached to a new group that happened to reuse the id.
        assertEquals(emptyList<SourceGroupMemberEntity>(), database.sourceGroupDao().observeMembers().first())
    }

    @Test
    fun `removed members go back to the slots they left, whichever is undone first`() = runTest {
        val id = store.create("Mixed")
        listOf(channel, podcast, third).forEach { store.toggleMember(id, it) }
        val first = checkNotNull(store.removeMember(id, channel.id))
        val second = checkNotNull(store.removeMember(id, podcast.id))

        store.restoreMember(id, channel, first)
        store.restoreMember(id, podcast, second)

        assertEquals(listOf(channel, podcast, third), store.observeGroups().first().single().sources)
    }

    @Test
    fun `a slot taken since is given back and the newcomer moves down`() = runTest {
        val id = store.create("Mixed")
        listOf(channel, podcast).forEach { store.toggleMember(id, it) }
        val slot = checkNotNull(store.removeMember(id, podcast.id))
        store.toggleMember(id, third)

        store.restoreMember(id, podcast, slot)

        assertEquals(listOf(channel, podcast, third), store.observeGroups().first().single().sources)
    }

    @Test
    fun `restoring a member that is already back changes nothing, and removing a stranger gives no slot`() = runTest {
        val id = store.create("Mixed")
        listOf(channel, podcast).forEach { store.toggleMember(id, it) }
        val slot = checkNotNull(store.removeMember(id, channel.id))
        store.toggleMember(id, channel)

        store.restoreMember(id, channel, slot)

        assertEquals(listOf(podcast, channel), store.observeGroups().first().single().sources)
        assertNull(store.removeMember(id, third.id))
    }

    @Test
    fun `renaming keeps the membership`() = runTest {
        val id = store.create("Politics")
        store.toggleMember(id, channel)

        store.rename(id, "UK politics")

        val group = store.observeGroups().first().single()
        assertEquals("UK politics", group.name)
        assertEquals(listOf(channel), group.sources)
    }
}
