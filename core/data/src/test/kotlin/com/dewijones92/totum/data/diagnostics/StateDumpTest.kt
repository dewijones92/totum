package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.ask.state.StateTestData
import com.dewijones92.totum.data.backup.BackupLabel
import com.dewijones92.totum.data.backup.BackupPlaylist
import com.dewijones92.totum.data.backup.BackupProgress
import com.dewijones92.totum.data.backup.BackupQueueGroup
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

class StateDumpTest {

    private val homeToken = "HOME-DEVICE-TOKEN-8c1d2e3f4a5b"
    private val prowlarrKey = "PROWLARR-KEY-77aa88bb99cc"
    private val youtubeRefresh = "1//0gYOUTUBE-REFRESH-TOKEN-zzzz1111"
    private val youtubeAccess = "ya29.YOUTUBE-ACCESS-TOKEN-yyyy2222"
    private val cookieValue = "SAPISID-COOKIE-VALUE-xxxx3333"
    private val homeHost = "myhome.example.net"
    private val screenKey = "PC-SCREEN-ACCESS-KEY-zzzz4444"
    private val googlePhotosRefresh = "1//GOOGLE-PHOTOS-REFRESH-TOKEN-wwww5555"

    private val deviceLabel = "Tablet on the kitchen shelf"

    private val preferences: Map<String, Map<String, Any?>> = mapOf(
        "totum_settings" to mapOf(
            "home_server" to homeHost,
            "home_server_token" to homeToken,
            "prowlarr_api_key" to prowlarrKey,
            "gapless_queue" to true,
            "wifi_max_height" to 1080,
        ),
        "youtube_account" to mapOf("access_token" to youtubeAccess, "refresh_token" to youtubeRefresh),
        "totum_visitor" to mapOf("visitor_data" to cookieValue),
        "totum_screen" to mapOf("key" to screenKey),
        "google_photos_auth" to mapOf("refresh" to googlePhotosRefresh),
        "totum_drive_backup" to mapOf("folder" to "content://com.google.android.apps.docs/tree/abcdef"),
        "totum_my_devices" to mapOf("labels" to """[{"signIn":"b2","mark":{"label":"$deviceLabel"}}]"""),
        "exsurge" to mapOf("state.v1" to """{"phase":"IDLE","stepsToday":1200,"authToken":"$homeToken"}"""),
        "daily_alarms" to mapOf("alarms.v1" to """[{"id":"pickup","time":"17:30"}]"""),
        "totum_pins" to mapOf("tags" to setOf("a", "b")),
    )

    private val events = StateTestData.events + Breadcrumbs.Entry(
        StateTestData.NOW,
        "home",
        "token $homeToken sent to https://totum.$homeHost/fetch and cookie $cookieValue",
        9,
    )

    private fun built(preferences: Map<String, Map<String, Any?>> = this.preferences) = StateDump.build(
        StateTestData.inputs(
            events = events,
            secrets = listOf(homeToken, prowlarrKey),
            hosts = HomeServerHosts.allFor(listOf(homeHost)),
        ),
        preferences,
    )

    private fun gunzip(bytes: ByteArray): String =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `the dump is gzip and holds the backup, the ask state and the preferences`() {
        val dump = built()

        assertEquals(0x1f, dump.gzipped[0].toInt() and 0xff)
        assertEquals(0x8b, dump.gzipped[1].toInt() and 0xff)
        val text = gunzip(dump.gzipped)
        listOf("\"format\"", "\"backup\"", "\"state\"", "\"preferences\"").forEach {
            assertTrue("$it missing", text.contains(it))
        }
        assertEquals(StateDump.FORMAT, StateDump.unpack(dump.gzipped)["format"].toString().toInt())
    }

    @Test
    fun `no sign-in token, key, cookie or home-server address survives anywhere in the dump`() {
        val text = gunzip(built().gzipped)

        listOf(
            homeToken,
            prowlarrKey,
            youtubeRefresh,
            youtubeAccess,
            cookieValue,
            homeHost,
            StateTestData.SECRET_TOKEN,
            StateTestData.GOOGLE_SIG,
            StateTestData.SECRET_FEED_KEY,
        ).forEach { secret ->
            assertFalse("\"$secret\" is in the dump", text.contains(secret))
        }
    }

    @Test
    fun `what a dump says of its builds goes through the redactor like the rest`() {
        val dump = StateDump.build(
            StateTestData.inputs(secrets = listOf(prowlarrKey), hosts = HomeServerHosts.allFor(listOf(homeHost))),
            preferences,
            builds = {
                listOf("stopped at totum.$homeHost with $prowlarrKey", "password=\"made-up-value\" after 12 ms")
            },
        )

        val told = StateDump.unpack(dump.gzipped)["builds"].toString()
        listOf(homeHost, prowlarrKey, "made-up-value").forEach {
            assertFalse("\"$it\" is in $told", told.contains(it))
        }
        listOf("stopped at ", "after 12 ms").forEach { assertTrue(told, told.contains(it)) }
    }

    @Test
    fun `credential files are left out whole, not just scrubbed`() {
        val text = gunzip(built().gzipped)

        listOf(
            "youtube_account",
            "totum_visitor",
            "totum_screen",
            screenKey,
            "google_photos_auth",
            googlePhotosRefresh,
            "totum_drive_backup",
            "content://com.google.android.apps.docs",
            "totum_my_devices",
            deviceLabel,
        ).forEach {
            assertFalse("\"$it\" is in the dump", text.contains(it))
        }
        assertTrue(text.contains("exsurge"))
        assertTrue(text.contains("daily_alarms"))
    }

    @Test
    fun `preferences keep their types and a stored JSON value is read as JSON`() {
        val prefs = StateDump.unpack(built().gzipped)["preferences"].toString()

        assertTrue(prefs, prefs.contains("\"gapless_queue\":true"))
        assertTrue(prefs, prefs.contains("\"wifi_max_height\":1080"))
        assertTrue(prefs, prefs.contains("\"stepsToday\":1200"))
        assertTrue(prefs, prefs.contains("\"time\":\"17:30\""))
        assertTrue(prefs, prefs.contains("\"tags\":[\"a\",\"b\"]"))
    }

    @Test
    fun `names in a state dump are cleaned like values, and two that become the same both stay`() {
        val homes = listOf(homeHost, homeHost.uppercase()).map { "from:https://$it" }
        val named = homes.zip(listOf("one", "two")).toMap() + ("x" to "y")
        val dump = built(mapOf("totum_pins" to named)).gzipped
        val text = gunzip(dump)

        assertFalse(text, text.contains(homeHost, ignoreCase = true))
        val pins = StateDump.unpack(dump)
            .getValue("preferences").jsonObject.getValue("totum_pins").jsonObject
        assertEquals(setOf("from:https://<home-server>", "from:https://<home-server> (2)", "x"), pins.keys)
        assertEquals(setOf("one", "two", "y"), pins.values.map { it.jsonPrimitive.content }.toSet())
    }

    @Test
    fun `the backup in the dump can be restored and carries the live queue`() {
        val backup = StateDump.backupOf(StateDump.unpack(built().gzipped))

        assertNotNull(backup)
        assertEquals(StateTestData.queue.map { it.item.item.id.value }, backup!!.queue.map { it.itemId })
        assertEquals(StateTestData.backup.playlists.map { it.name }, backup.playlists.map { it.name })
        assertEquals(StateTestData.backup.history.map { it.itemId }, backup.history.map { it.itemId })
        assertEquals(StateTestData.backup.progress.map { it.itemId }, backup.progress.map { it.itemId })
        assertEquals(StateTestData.backup.groups.map { it.name }, backup.groups.map { it.name })
        assertFalse(backup.settings.containsKey("homeServerToken"))
        assertEquals("true", backup.settings["autoPlayNext"])
    }

    @Test
    fun `which show or item a hand has labelled is not in the dump`() {
        val given = StateTestData.inputs()
        val labels = listOf(BackupLabel("https://example.com/made-up-feed", ofMaker = true, voices = "SEVERAL"))
        val dump = StateDump.build(given.copy(backup = given.backup.copy(labels = labels)), preferences).gzipped

        assertFalse("made-up-feed" in gunzip(dump))
        assertEquals(emptyList<BackupLabel>(), StateDump.backupOf(StateDump.unpack(dump))!!.labels)
    }

    @Test
    fun `a file on the phone is short in the dump, and a dump that is loaded never stores the short id`() {
        val whole = PhoneMediaIds.id(PhoneMediaKind.AUDIO, PhoneMediaIds.keyOf("42", "/made/up/Tin boat.m4a")).value
        val file = StateTestData.media(whole, "Tin boat")
        val stays = StateTestData.queue.first()
        val given = StateTestData.inputs()
        val dump = StateDump.build(
            given.copy(
                queue = QueueSnapshot(listOf(QueueEntry(file), stays)),
                backup = given.backup.copy(
                    playlists = listOf(BackupPlaylist("Mixed", listOf(file.toBackup(), stays.item.toBackup()))),
                    history = listOf(file.toBackup()),
                    progress = listOf(BackupProgress(whole, 9_000), BackupProgress("v1", 0)),
                    cancelledDownloads = listOf(whole),
                    queueGroups = listOf(BackupQueueGroup("g", "Together", listOf(whole, "v1"))),
                ),
            ),
            preferences,
        ).gzipped

        val text = gunzip(dump)
        assertTrue("\"phone:audio:42\"" in text)
        assertFalse(whole in text)
        val loaded = StateDump.backupOf(StateDump.unpack(dump))!!
        assertEquals(listOf("v1"), loaded.queue.map { it.itemId })
        assertEquals(listOf("v1"), loaded.queueGroups.flatMap { it.itemIds })
        assertEquals(listOf("v1"), loaded.playlists.single().items.map { it.itemId })
        assertEquals(listOf("v1"), loaded.progress.map { it.itemId })
        assertTrue(loaded.history.isEmpty())
        assertTrue(loaded.cancelledDownloads.isEmpty())
    }

    @Test
    fun `a preference file nobody has classified is left out and named`() {
        val dump = StateDump.build(
            StateTestData.inputs(),
            preferences + mapOf(
                "somebody_elses_file" to mapOf("made-up-name" to "made-up-value"),
                "totum_seen_bell" to mapOf("seen" to setOf("made-up-item")),
            ),
        )

        val text = gunzip(dump.gzipped)
        assertEquals(listOf("somebody_elses_file"), dump.leftOut.unclassifiedFiles)
        listOf("somebody_elses_file", "made-up-name", "made-up-value").forEach {
            assertFalse("\"$it\" is in the dump", text.contains(it))
        }
        assertTrue(text.contains("totum_seen_bell"))
        assertTrue(text.contains("made-up-item"))
    }

    @Test
    fun `no file is both kept and a credential file`() {
        assertEquals(emptyList<String>(), PreferenceFiles.CREDENTIALS.filter { it in PreferenceFiles.KEPT })
    }

    @Test
    fun `something that is not a dump has no backup`() {
        assertNull(StateDump.backupOf(StateDump.unpack(StateDump.packText("""{"hello":1}"""))))
    }
}
