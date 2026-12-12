package com.dewijones92.totum.notifications

import android.app.PendingIntent
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.MediaItemId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A download's Cancel button used to be built from a 16-bit slice of the
 * item id's hash code, so two downloads in the same bucket shared one
 * PendingIntent and Cancel hit the wrong download. The ids below are a
 * real colliding pair: both hash to 0x92b6 in the low 16 bits
 * ("video-190" = 1331729078, "video-3205" = -1666018634).
 * Each Cancel intent now carries its own NoticeKey identity
 * (ADR 240), so the two are distinct. This pins on a device the
 * PendingIntent identity (filterEquals) that NoticeKeyTest cannot.
 */
class DownloadCancelReceiverTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun collidingIdsGetDifferentCancelIntents() {
        val first = DownloadCancelReceiver.cancelIntent(context, MediaItemId("video-190"))
        val second = DownloadCancelReceiver.cancelIntent(context, MediaItemId("video-3205"))
        try {
            assertNotEquals(first, second)
        } finally {
            first.cancel()
            second.cancel()
        }
    }

    @Test
    fun sameIdTwiceReturnsTheSameCancelIntent() {
        val first = DownloadCancelReceiver.cancelIntent(context, MediaItemId("video-190"))
        val second = DownloadCancelReceiver.cancelIntent(context, MediaItemId("video-190"))
        try {
            assertEquals(first, second)
        } finally {
            first.cancel()
            second.cancel()
        }
    }

    @Test
    fun cancelIntentCarriesItsOwnNoticeKeyIdentity() {
        val id = MediaItemId("video-190")
        val created = DownloadCancelReceiver.cancelIntent(context, id)
        try {
            assertNotNull(lookupByIdentity(id))
            assertNull(lookupByIdentity(MediaItemId("video-3205")))
        } finally {
            created.cancel()
        }
    }

    @Test
    fun realShapedIdsGetDifferentCancelIntents() {
        val video = DownloadCancelReceiver.cancelIntent(context, MediaItemId("dQw4w9WgXcQ"))
        val episode = DownloadCancelReceiver.cancelIntent(
            context,
            MediaItemId("https://feeds.example.com/episode-42"),
        )
        try {
            assertNotEquals(video, episode)
            assertNotNull(lookupByIdentity(MediaItemId("dQw4w9WgXcQ")))
            assertNotNull(lookupByIdentity(MediaItemId("https://feeds.example.com/episode-42")))
        } finally {
            video.cancel()
            episode.cancel()
        }
    }

    private fun lookupByIdentity(id: MediaItemId): PendingIntent? {
        val key = NoticeKey(NoticeKind.DOWNLOAD_CANCEL, id.value)
        val intent = Intent(context, DownloadCancelReceiver::class.java)
            .setAction("com.dewijones92.totum.DOWNLOAD_CANCEL")
        key.identify(intent)
        return PendingIntent.getBroadcast(
            context,
            key.kind.code,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
