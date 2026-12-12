package com.dewijones92.totum.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeKeyTest {

    private fun oldSlice(id: String) = id.hashCode() and 0xFFFF

    private val collidingPair: Pair<String, String> = run {
        val ids = (0 until SEARCH_LIMIT).map { "item-$it" }
        val bySlice = ids.groupBy(::oldSlice).values.first { it.size > 1 }
        bySlice[0] to bySlice[1]
    }

    @Test
    fun theFixtureReallyCollidesUnderTheOldSixteenBitSlice() {
        val (a, b) = collidingPair
        assertNotEquals(a, b)
        assertEquals(oldSlice(a), oldSlice(b))
    }

    @Test
    fun twoItemsThatCollideUnderTheOldSchemeGetDistinctNotificationsAndIntents() {
        val (a, b) = collidingPair
        val first = NoticeKey(NoticeKind.DOWNLOAD_RUNNING, a)
        val second = NoticeKey(NoticeKind.DOWNLOAD_RUNNING, b)

        assertNotEquals("the notification tag must differ", first.tag, second.tag)
        assertNotEquals("the PendingIntent identity must differ", first.identity, second.identity)
        assertEquals("one number per kind; the tag is what tells items apart", first.id, second.id)
    }

    @Test
    fun theCancelButtonOfTwoCollidingDownloadsIsTwoIntents() {
        val (a, b) = collidingPair
        assertNotEquals(
            NoticeKey(NoticeKind.DOWNLOAD_CANCEL, a).identity,
            NoticeKey(NoticeKind.DOWNLOAD_CANCEL, b).identity,
        )
    }

    @Test
    fun theSameItemInTwoKindsIsTwoNotices() {
        val one = NoticeKey(NoticeKind.DOWNLOAD_RUNNING, "abc")
        val other = NoticeKey(NoticeKind.GROUP_NEWS, "abc")
        assertNotEquals(one.tag, other.tag)
        assertNotEquals(one.identity, other.identity)
        assertNotEquals(one.id, other.id)
    }

    @Test
    fun everyKindHasItsOwnSlugAndItsOwnNumber() {
        val kinds = NoticeKind.entries
        assertEquals(kinds.size, kinds.map { it.slug }.toSet().size)
        assertEquals(kinds.size, kinds.map { it.code }.toSet().size)
    }

    @Test
    fun theSameItemAlwaysGivesTheSameIdentityBecauseCancellingNeedsToFindIt() {
        assertEquals(
            NoticeKey(NoticeKind.ALARM_ACTION, "pickup").identity,
            NoticeKey(NoticeKind.ALARM_ACTION, "pickup").identity,
        )
        assertEquals(
            NoticeKey(NoticeKind.ALARM_ACTION, "pickup").tag,
            NoticeKey(NoticeKind.ALARM_ACTION, "pickup").tag,
        )
    }

    @Test
    fun anIdWithSlashesQueriesAndPercentsStaysDistinct() {
        val keys = listOf("a/b", "a%2Fb", "a b", "a+b", "https://x.test/feed?id=1&x=2", "")
        val identities = keys.map { NoticeKey(NoticeKind.HOME_NOTICE, it).identity }
        assertEquals(keys.size, identities.toSet().size)
        identities.forEach { assertTrue(it, it.startsWith("totum-notice://home-notice/")) }
        identities.forEach { assertFalse(it, it.removePrefix("totum-notice://home-notice/").contains('/')) }
    }

    @Test
    fun aListOfIdsIsOneKeyInOrder() {
        val ab = NoticeKey.of(NoticeKind.ITEM_ACTION, listOf("a", "b"))
        val ba = NoticeKey.of(NoticeKind.ITEM_ACTION, listOf("b", "a"))
        val a = NoticeKey.of(NoticeKind.ITEM_ACTION, listOf("a"))
        assertNotEquals(ab.identity, ba.identity)
        assertNotEquals(ab.identity, a.identity)
        assertNotEquals(
            "a list of ids that joins like another id is still its own key",
            NoticeKey.of(NoticeKind.ITEM_ACTION, listOf("a,b")).identity,
            ab.identity,
        )
    }

    @Test
    fun aRunningDownloadNoticeFromBeforeTheChangeIsRecognisedAndNothingElseIs() {
        val downloads = "downloads"
        val child = LegacyNotices.CHILD_BASE + 5
        val home = LegacyNotices.HOME_BASE + 9
        assertTrue(LegacyNotices.isStuck(null, child, downloads, true, downloads))
        assertTrue(LegacyNotices.isStuck(null, home, downloads, true, downloads))
        assertFalse(
            "a tagged notice is the new scheme",
            LegacyNotices.isStuck("tag", child, downloads, true, downloads)
        )
        assertFalse(
            "another channel's notice that shares the number",
            LegacyNotices.isStuck(null, 4201, "data_saver", true, downloads)
        )
        assertFalse("a finished one can be swiped", LegacyNotices.isStuck(null, child, downloads, false, downloads))
        assertFalse("out of range", LegacyNotices.isStuck(null, 200, downloads, true, downloads))
        assertFalse(
            "out of range",
            LegacyNotices.isStuck(null, LegacyNotices.HOME_BASE + 0x10000, downloads, true, downloads)
        )
    }

    private companion object {
        const val SEARCH_LIMIT = 100_000
    }
}
