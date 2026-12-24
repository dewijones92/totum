package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class KeptWhereTest {

    private val video = MediaItemId("dQw4w9WgXcQ")
    private val jellyfin = MediaItemId("jellyfin:00112233445566778899aabbccddeeff")
    private val phoneVideo = PhoneMediaIds.id(PhoneMediaKind.VIDEO, PhoneMediaIds.keyOf("42", "/sdcard/a.mp4"))
    private val nothing = DownloadState.NotDownloaded
    private val forGood = DownloadState.Failed("Private video")
    private val onPhone = DownloadState.Downloaded("/v.mp4", height = 720)

    private fun here(vararg copies: KeptCopy) = KeptWhere.Here(copies.toList())

    @Test
    fun `an unsaved item is not saved once the Pi has answered, or when there is no Pi`() {
        assertEquals(KeptWhere.NotSaved, keptWhere(video, nothing, null, PiSays.HasNothing))
        assertEquals(KeptWhere.NotSaved, keptWhere(video, nothing, null, PiSays.NoPi))
    }

    @Test
    fun `with nothing heard from the Pi it says it does not know, never not saved`() {
        assertEquals(KeptWhere.NotKnown, keptWhere(video, nothing, null, PiSays.NotHeard))
        assertEquals(KeptWhere.NotKnown, keptWhere(video, forGood, null, PiSays.NotHeard))
    }

    @Test
    fun `a Jellyfin film is on the Pi whatever the Pi has said about jobs`() {
        val onPi = here(KeptCopy(CopyPlace.PI, CopyForm.VIDEO))
        listOf(PiSays.NoPi, PiSays.NotHeard, PiSays.HasNothing, PiSays.OnItsWay).forEach { said ->
            assertEquals("$said", onPi, keptWhere(jellyfin, nothing, null, said))
        }
        assertEquals(
            here(KeptCopy(CopyPlace.PI, CopyForm.VIDEO, 1080, 9)),
            keptWhere(jellyfin, nothing, null, PiSays.HasIt(CopyForm.VIDEO, 1080, 9)),
        )
    }

    @Test
    fun `a phone file is on the phone, in its own form`() {
        assertEquals(
            here(KeptCopy(CopyPlace.PHONE, CopyForm.VIDEO, bytes = 5)),
            keptWhere(phoneVideo, nothing, 5, PiSays.HasNothing),
        )
        assertEquals(
            here(KeptCopy(CopyPlace.PHONE, CopyForm.SOUND)),
            keptWhere(PhoneMediaIds.id(PhoneMediaKind.AUDIO, "1"), nothing, null, PiSays.NotHeard),
        )
        assertEquals(
            here(KeptCopy(CopyPlace.PHONE, CopyForm.PICTURE)),
            keptWhere(PhoneMediaIds.id(PhoneMediaKind.PHOTO, "1"), nothing, null, PiSays.NoPi),
        )
    }

    @Test
    fun `both copies are said, and a sound copy never claims a height`() {
        assertEquals(
            here(KeptCopy(CopyPlace.PHONE, CopyForm.VIDEO, 720, 7), KeptCopy(CopyPlace.PI, CopyForm.SOUND, null, 3)),
            keptWhere(video, onPhone, 7, PiSays.HasIt(CopyForm.SOUND, height = 1080, bytes = 3)),
        )
    }

    @Test
    fun `something being fetched is on its way, and a copy that exists is said first`() {
        val fetching = DownloadState.Downloading(1, 2)
        assertEquals(KeptWhere.OnItsWay, keptWhere(video, fetching, null, PiSays.NotHeard))
        assertEquals(KeptWhere.OnItsWay, keptWhere(video, nothing, null, PiSays.OnItsWay))
        assertEquals(
            here(KeptCopy(CopyPlace.PI, CopyForm.VIDEO)),
            keptWhere(video, fetching, null, PiSays.HasIt(CopyForm.VIDEO)),
        )
    }

    @Test
    fun `what can never be saved says so, unless a copy exists after all`() {
        assertEquals(KeptWhere.NeverSaved, keptWhere(video, forGood, null, PiSays.HasNothing))
        assertEquals(KeptWhere.NeverSaved, keptWhere(video, nothing, null, PiSays.NotHeard, opensElsewhere = true))
        assertEquals(KeptWhere.NotSaved, keptWhere(video, DownloadState.Failed("timed out"), null, PiSays.NoPi))
        assertEquals(
            here(KeptCopy(CopyPlace.PI, CopyForm.VIDEO)),
            keptWhere(video, forGood, null, PiSays.HasIt(CopyForm.VIDEO)),
        )
    }

    @Test
    fun `while the Pi is being asked nothing is claimed, but what is known is still said`() {
        val sound = DownloadState.Downloaded("/a.m4a", audioOnly = true)
        assertEquals(KeptWhere.Asking, keptWhere(video, nothing, null, PiSays.Asking))
        assertEquals(
            here(KeptCopy(CopyPlace.PHONE, CopyForm.SOUND)),
            keptWhere(video, sound, null, PiSays.Asking),
        )
        assertEquals(KeptWhere.NeverSaved, keptWhere(video, nothing, null, PiSays.Asking, opensElsewhere = true))
    }

    @Test
    fun `the Pi files a phone file under its own id and everything else under the item's`() {
        assertEquals(video, video.idOnThePi)
        assertEquals(HomeFileIds.id(PhoneMediaKind.VIDEO, "/sdcard/a.mp4"), phoneVideo.idOnThePi)
        val photo = PhoneMediaIds.id(PhoneMediaKind.PHOTO, PhoneMediaIds.keyOf("7", "/sdcard/a.jpg"))
        assertEquals(photo, photo.idOnThePi)
    }
}
