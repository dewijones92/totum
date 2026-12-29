package com.dewijones92.totum.backup

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.domain.MediaFilter
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.SourceSkips
import com.dewijones92.totum.playback.CaptionChoice
import com.dewijones92.totum.playback.SilenceMode
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.DownloadPlace
import com.dewijones92.totum.settings.InMemoryAppPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class PreferenceBackupTest {

    private val warnings = mutableListOf<String>()

    @After
    fun silence() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    private fun capturingWarnings() {
        Diag.sink = Diag.Sink { level, tag, message, _ ->
            if (level == Diag.Level.WARN && tag == "backup") warnings += message
        }
    }

    private fun InMemoryAppPreferences.withEverySettingAdded17Dec(): InMemoryAppPreferences = apply {
        setDataLimitMb(1024)
        setTidyQueue(false)
        setTidyAfterDays(3)
        setSilenceMode(SilenceMode.STANDARD)
        setRepeatMode(RepeatMode.GROUP_SHUFFLED)
        setSendReportsToHome(false)
        setReportGesture(false)
        setCopyHomeOnWifi(true)
        setSharePlaylists(false)
        setDownloadChoice(DownloadChoice.Video(720))
        setHomeServer("home.example.test", "")
        setMediaFilter(MediaFilter.UNPLAYED)
    }

    private fun AppPreferences.Settings.added17Dec(): List<Any?> = listOf(
        dataLimitMb,
        tidyQueue,
        tidyAfterDays,
        silenceMode,
        repeatMode,
        sendReportsToHome,
        reportGesture,
        copyHomeOnWifi,
        sharePlaylists,
        downloadChoice,
        homeServerBase,
        mediaFilter,
    )

    private fun roundTrip(
        onOther: InMemoryAppPreferences.() -> Unit = {},
        onPhone: InMemoryAppPreferences.() -> Unit,
    ): AppPreferences.Settings {
        val phone = InMemoryAppPreferences().apply(onPhone)
        val other = InMemoryAppPreferences().apply(onOther)
        other.asBackupSettings().restore(phone.asBackupSettings().export())
        return other.settings.value
    }

    @Test
    fun `the data limit, tidy, repeat, silence, reports, copy home, download, server and filter come back`() {
        val came = roundTrip { withEverySettingAdded17Dec() }

        assertEquals(1024, came.dataLimitMb)
        assertEquals(false, came.tidyQueue)
        assertEquals(3, came.tidyAfterDays)
        assertEquals(SilenceMode.STANDARD, came.silenceMode)
        assertEquals(RepeatMode.GROUP_SHUFFLED, came.repeatMode)
        assertEquals(false, came.sendReportsToHome)
        assertEquals(false, came.reportGesture)
        assertEquals(true, came.copyHomeOnWifi)
        assertEquals(false, came.sharePlaylists)
        assertEquals(DownloadChoice.Video(720), came.downloadChoice)
        assertEquals("home.example.test", came.homeServerBase)
        assertEquals(MediaFilter.UNPLAYED, came.mediaFilter)
    }

    @Test
    fun `whether the AI at home is asked who talks comes back, both ways`() {
        listOf(true, false).forEach { on ->
            assertEquals(on, roundTrip({ setAskWhoTalks(!on) }) { setAskWhoTalks(on) }.askWhoTalks)
        }
    }

    @Test
    fun `whether labels are worked out while charging comes back, both ways`() {
        listOf(true, false).forEach { on ->
            val came = roundTrip({ setLabelsWhileCharging(!on) }) { setLabelsWhileCharging(on) }
            assertEquals(on, came.labelsWhileCharging)
        }
    }

    @Test
    fun `each repeat, silence and filter choice comes back as itself`() {
        RepeatMode.entries.forEach { mode ->
            assertEquals("$mode", mode, roundTrip { setRepeatMode(mode) }.repeatMode)
        }
        SilenceMode.entries.forEach { mode ->
            val differs = SilenceMode.entries.first { it != mode }
            assertEquals("$mode", mode, roundTrip({ setSilenceMode(differs) }) { setSilenceMode(mode) }.silenceMode)
        }
        MediaFilter.entries.forEach { filter ->
            assertEquals("$filter", filter, roundTrip { setMediaFilter(filter) }.mediaFilter)
        }
    }

    @Test
    fun `the remembered download choice comes back as ask, sound, best video or a capped video`() {
        listOf(null, DownloadChoice.Sound, DownloadChoice.Video(null), DownloadChoice.Video(720)).forEach { choice ->
            val differs = if (choice == DownloadChoice.Sound) DownloadChoice.Video(480) else DownloadChoice.Sound

            val came = roundTrip({ setDownloadChoice(differs) }) { setDownloadChoice(choice) }

            assertEquals("choice=$choice", choice, came.downloadChoice)
        }
    }

    @Test
    fun `a restored home server keeps this phone's own prowlarr key`() {
        val phone = InMemoryAppPreferences().apply { setHomeServer("home.example.test", "the-phone-key") }
        val other = InMemoryAppPreferences().apply { setHomeServer("", "the-other-key") }

        other.asBackupSettings().restore(phone.asBackupSettings().export())

        assertEquals("home.example.test", other.settings.value.homeServerBase)
        assertEquals("the-other-key", other.settings.value.prowlarrApiKey)
    }

    @Test
    fun `a backup from before these settings were carried leaves this phone's values alone`() {
        val added = setOf(
            "dataLimitMb", "tidyQueue", "tidyAfterDays", "silenceMode", "repeatMode", "sendReportsToHome",
            "reportGesture", "copyHomeOnWifi", "downloadChoice", "homeServerBase", "mediaFilter",
            "sharePlaylists",
        )
        val older = InMemoryAppPreferences().asBackupSettings().export() - added
        val other = InMemoryAppPreferences().withEverySettingAdded17Dec()
        val before = other.settings.value.added17Dec()

        other.asBackupSettings().restore(older)

        assertEquals(before, other.settings.value.added17Dec())
    }

    @Test
    fun `an unreadable value for each new setting is skipped, logged and leaves this phone's value`() {
        capturingWarnings()
        val unreadable = mapOf(
            "dataLimitMb" to "lots",
            "tidyQueue" to "maybe",
            "tidyAfterDays" to "-2",
            "silenceMode" to "LOUD",
            "repeatMode" to "FOREVER",
            "sendReportsToHome" to "maybe",
            "reportGesture" to "maybe",
            "copyHomeOnWifi" to "maybe",
            "sharePlaylists" to "maybe",
            "downloadChoice" to "video:tall",
            "homeServerBase" to "  ",
            "mediaFilter" to "SOMETHING_A_NEWER_BUILD_WROTE",
        )
        val other = InMemoryAppPreferences().withEverySettingAdded17Dec()
        val before = other.settings.value.added17Dec()

        other.asBackupSettings().restore(unreadable)

        assertEquals(before, other.settings.value.added17Dec())
        unreadable.keys.forEach { key ->
            assertTrue("no warning names $key: $warnings", warnings.any { "setting $key skipped" in it })
        }
    }

    @Test
    fun `the home server token, the prowlarr key and the sabr experiment never reach a backup`() {
        val phone = InMemoryAppPreferences().apply {
            setHomeServer("home.example.test", "prowlarr-secret-value")
            setHomeServerToken("token-secret-value")
            setSabrPlayback(true)
        }

        val exported = phone.asBackupSettings().export()

        listOf("homeServerToken", "prowlarrApiKey", "sabrPlayback").forEach { key ->
            assertTrue("$key was exported", exported.keys.none { it.equals(key, ignoreCase = true) })
        }
        assertTrue("a key mentions sabr: ${exported.keys}", exported.keys.none { "sabr" in it.lowercase() })
        assertTrue(
            "a secret reached the backup",
            exported.values.none { "prowlarr-secret-value" in it || "token-secret-value" in it },
        )
    }

    @Test
    fun `the remembered download place comes back as ask, the phone or home`() {
        listOf(null, DownloadPlace.PHONE, DownloadPlace.HOME).forEach { place ->
            val differs = if (place == DownloadPlace.HOME) DownloadPlace.PHONE else DownloadPlace.HOME

            val came = roundTrip({ setDownloadPlace(differs) }) { setDownloadPlace(place) }

            assertEquals("place=$place", place, came.downloadPlace)
        }
    }

    @Test
    fun `a backup from before the download place was carried leaves this phone's place alone`() {
        val older = InMemoryAppPreferences().asBackupSettings().export() - "downloadPlace"
        val other = InMemoryAppPreferences().apply { setDownloadPlace(DownloadPlace.HOME) }

        other.asBackupSettings().restore(older)

        assertEquals(DownloadPlace.HOME, other.settings.value.downloadPlace)
    }

    @Test
    fun `an unreadable download place is skipped, logged and leaves this phone's place`() {
        capturingWarnings()
        val other = InMemoryAppPreferences().apply { setDownloadPlace(DownloadPlace.PHONE) }

        other.asBackupSettings().restore(mapOf("downloadPlace" to "garage"))

        assertEquals(DownloadPlace.PHONE, other.settings.value.downloadPlace)
        assertTrue("no warning names downloadPlace: $warnings", warnings.any { "setting downloadPlace skipped" in it })
    }

    @Test
    fun `every setting is either in a backup or left out by decision`() {
        val fields = AppPreferences.Settings::class.java.declaredFields
            .filterNot { Modifier.isStatic(it.modifiers) }
            .map { it.name }
        val exported = InMemoryAppPreferences().asBackupSettings().export().keys

        val leftOut = fields.filter { field -> exported.none { it.startsWith(field) } }.toSet()

        assertEquals(
            "a setting is neither backed up nor left out by decision (docs/features/drive-backup.md)",
            setOf("homeServerToken", "prowlarrApiKey", "sabrPlayback"),
            leftOut,
        )
    }

    @Test
    fun `a backup that somehow carries the secrets or the sabr switch restores none of them`() {
        val other = InMemoryAppPreferences().apply { setHomeServer("home.example.test", "kept-key") }

        other.asBackupSettings().restore(
            mapOf("homeServerToken" to "planted", "prowlarrApiKey" to "planted", "sabrPlayback" to "true"),
        )

        assertEquals("", other.settings.value.homeServerToken)
        assertEquals("kept-key", other.settings.value.prowlarrApiKey)
        assertEquals(false, other.settings.value.sabrPlayback)
    }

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
    fun `how varied a radio is reaches a backup and comes back`() {
        RadioVariety.entries.forEach { variety ->
            val phone = InMemoryAppPreferences().apply { setRadioVariety(variety) }
            val other = InMemoryAppPreferences()

            other.asBackupSettings().restore(phone.asBackupSettings().export())

            assertEquals("$variety", variety, other.settings.value.radioVariety)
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
    fun `subtitles switched off come back off, and the language they were in comes with them`() {
        val off = CaptionChoice(on = false, language = "cy")

        assertEquals(off, roundTrip { setCaptions(off) }.captions)
        assertEquals(
            "a phone with them off is told they were on",
            CaptionChoice(on = true, language = "fr"),
            roundTrip({ setCaptions(off) }) { setCaptions(CaptionChoice(on = true, language = "fr")) }.captions,
        )
    }

    @Test
    fun `a backup holding half of the subtitle choice keeps this phone's other half`() {
        val other = InMemoryAppPreferences().apply { setCaptions(CaptionChoice(on = false, language = "cy")) }

        other.asBackupSettings().restore(mapOf("captionLanguage" to "fr"))
        assertEquals(CaptionChoice(on = false, language = "fr"), other.settings.value.captions)

        other.asBackupSettings().restore(mapOf("captionsOn" to "maybe", "captionLanguage" to " "))
        assertEquals(CaptionChoice(on = false, language = "fr"), other.settings.value.captions)

        other.asBackupSettings().restore(emptyMap())
        assertEquals(CaptionChoice(on = false, language = "fr"), other.settings.value.captions)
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
