package com.dewijones92.totum.backup

import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.SourceSkips
import com.dewijones92.totum.settings.InMemoryAppPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

class PreferenceBackupTest {

    @Test
    fun `the rewind switch, the explore cap and each show's intro and outro reach a backup and come back`() {
        val phone = InMemoryAppPreferences().apply {
            setRewindOnResume(false)
            setSilentTailEnds(false)
            setInboxAll(true)
            setInboxSource(SourceId("https://example.com/feed.xml"), true)
            setExploreCap(5)
            setSourceSkips(SourceId("show"), SourceSkips(introEndMs = 83_000, outroLengthMs = 45_000))
            setSourceSkips(SourceId("UCchannel"), SourceSkips(introEndMs = 12_000))
        }
        val other = InMemoryAppPreferences()

        other.asBackupSettings().restore(phone.asBackupSettings().export())

        assertEquals(false, other.settings.value.rewindOnResume)
        assertEquals(false, other.settings.value.silentTailEnds)
        assertEquals(true, other.settings.value.inboxAll)
        assertEquals(setOf("https://example.com/feed.xml"), other.settings.value.inboxSources)
        assertEquals(5, other.settings.value.exploreCap)
        assertEquals(phone.settings.value.sourceSkips, other.settings.value.sourceSkips)
    }

    @Test
    fun `quiet groups and the subscription alert switches reach a backup and come back`() {
        val phone = InMemoryAppPreferences().apply {
            setGroupNotifications("travel", false)
            setGroupNotifications("music", false)
            setGroupNotifications("music", true)
            setYouTubeUploadAlerts(false)
        }
        val other = InMemoryAppPreferences()

        other.asBackupSettings().restore(phone.asBackupSettings().export())

        assertEquals(setOf("travel"), other.settings.value.quietGroups)
        assertEquals(false, other.settings.value.youTubeUploadAlerts)
        assertEquals(true, other.settings.value.podcastEpisodeAlerts)
    }

    @Test
    fun `each target's switch off when the timer ends reaches a backup and comes back`() {
        val phone = InMemoryAppPreferences().apply {
            setSwitchOffWhenTimerEnds("lg-tv", true)
            setSwitchOffWhenTimerEnds("kodi", true)
            setSwitchOffWhenTimerEnds("kodi", false)
        }
        val other = InMemoryAppPreferences()

        other.asBackupSettings().restore(phone.asBackupSettings().export())

        assertEquals(setOf("lg-tv"), other.settings.value.switchOffTargets)
    }

    @Test
    fun `the remembered bulk play placement reaches a backup and comes back`() {
        PlayPlacement.entries.forEach { placement ->
            val phone = InMemoryAppPreferences().apply { setPlayPlacement(placement) }
            val other = InMemoryAppPreferences()

            other.asBackupSettings().restore(phone.asBackupSettings().export())

            assertEquals("$placement", placement, other.settings.value.playPlacement)
        }
    }

    @Test
    fun `a backup from before the placement was remembered restores and leaves it at now`() {
        val older = InMemoryAppPreferences().asBackupSettings().export() - "playPlacement"
        val other = InMemoryAppPreferences()

        other.asBackupSettings().restore(older)

        assertEquals(PlayPlacement.NOW, other.settings.value.playPlacement)
    }

    @Test
    fun `an unknown stored placement is skipped and the current one stays`() {
        val other = InMemoryAppPreferences().apply { setPlayPlacement(PlayPlacement.END) }

        other.asBackupSettings().restore(mapOf("playPlacement" to "SOMETHING_A_NEWER_BUILD_WROTE"))

        assertEquals(PlayPlacement.END, other.settings.value.playPlacement)
    }

    @Test
    fun `the remembered include shorts tick reaches a backup and comes back`() {
        listOf(true, false).forEach { ticked ->
            val phone = InMemoryAppPreferences().apply { setShuffleIncludeShorts(ticked) }
            val other = InMemoryAppPreferences().apply { setShuffleIncludeShorts(!ticked) }

            other.asBackupSettings().restore(phone.asBackupSettings().export())

            assertEquals("ticked=$ticked", ticked, other.settings.value.shuffleIncludeShorts)
        }
    }

    @Test
    fun `a backup from before the shorts tick was remembered restores and leaves it unticked`() {
        val older = InMemoryAppPreferences().asBackupSettings().export() - "shuffleIncludeShorts"
        val other = InMemoryAppPreferences()

        other.asBackupSettings().restore(older)

        assertEquals(false, other.settings.value.shuffleIncludeShorts)
    }

    @Test
    fun `an unreadable stored shorts tick is skipped and the current one stays`() {
        val other = InMemoryAppPreferences().apply { setShuffleIncludeShorts(true) }

        other.asBackupSettings().restore(mapOf("shuffleIncludeShorts" to "maybe"))

        assertEquals(true, other.settings.value.shuffleIncludeShorts)
    }

    @Test
    fun `the remembered random starts tick reaches a backup and comes back`() {
        listOf(true, false).forEach { ticked ->
            val phone = InMemoryAppPreferences().apply { setShuffleRandomStarts(ticked) }
            val other = InMemoryAppPreferences().apply { setShuffleRandomStarts(!ticked) }

            other.asBackupSettings().restore(phone.asBackupSettings().export())

            assertEquals("ticked=$ticked", ticked, other.settings.value.shuffleRandomStarts)
        }
    }

    @Test
    fun `a backup from before the random starts tick was remembered restores and leaves it unticked`() {
        val older = InMemoryAppPreferences().asBackupSettings().export() - "shuffleRandomStarts"
        val other = InMemoryAppPreferences()

        other.asBackupSettings().restore(older)

        assertEquals(false, other.settings.value.shuffleRandomStarts)
    }

    @Test
    fun `an unreadable stored random starts tick is skipped and the current one stays`() {
        val other = InMemoryAppPreferences().apply { setShuffleRandomStarts(true) }

        other.asBackupSettings().restore(mapOf("shuffleRandomStarts" to "maybe"))

        assertEquals(true, other.settings.value.shuffleRandomStarts)
    }

    @Test
    fun `the second caption language is off by default, and a chosen one reaches a backup and comes back`() {
        assertEquals(null, InMemoryAppPreferences().settings.value.secondCaptionLanguage)
        val phone = InMemoryAppPreferences().apply { setSecondCaptionLanguage("de") }
        val other = InMemoryAppPreferences()

        other.asBackupSettings().restore(phone.asBackupSettings().export())

        assertEquals("de", other.settings.value.secondCaptionLanguage)
    }

    @Test
    fun `an off second language restores as off, and a backup from before it existed leaves it as it was`() {
        val other = InMemoryAppPreferences().apply { setSecondCaptionLanguage("fr") }
        other.asBackupSettings().restore(InMemoryAppPreferences().asBackupSettings().export())
        assertEquals(null, other.settings.value.secondCaptionLanguage)

        val kept = InMemoryAppPreferences().apply { setSecondCaptionLanguage("fr") }
        kept.asBackupSettings().restore(
            InMemoryAppPreferences().asBackupSettings().export() - "secondCaptionLanguage",
        )
        assertEquals("fr", kept.settings.value.secondCaptionLanguage)
    }

    @Test
    fun `clearing both halves forgets the show`() {
        val prefs = InMemoryAppPreferences()
        prefs.setSourceSkips(SourceId("show"), SourceSkips(introEndMs = 83_000))

        prefs.setSourceSkips(SourceId("show"), SourceSkips())

        assertEquals(emptyMap<SourceId, SourceSkips>(), prefs.settings.value.sourceSkips)
    }
}
