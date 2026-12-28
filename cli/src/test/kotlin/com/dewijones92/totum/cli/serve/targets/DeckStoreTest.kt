package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DeckStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val state = TargetState(
        speaker("bar"),
        entries = listOf(TargetEntry(podcastItem("a"), "g", "Blonk", "My phone", reportsToYouTube = true)),
        at = 0,
        volume = 33,
        sound = SoundSettings(skipSilence = true, boost = VolumeBoost.AUTO),
    )

    @Test
    fun `a saved queue, its provenance and its sound come back as they were`() {
        val file = File(tmp.root, "target-bar.json")

        DeckStore(file).save(state, "bar")

        assertEquals(state, DeckStore(file).restore("bar"))
    }

    @Test
    fun `no file is no queue, and an unreadable one is no queue rather than a crash`() {
        assertNull(DeckStore(File(tmp.root, "none.json")).restore("bar"))
        val corrupt = tmp.newFile("corrupt.json").apply { writeText("{") }
        assertNull(DeckStore(corrupt).restore("bar"))
    }

    @Test
    fun `an unreadable queue is kept aside, so the next save does not overwrite the only copy of it`() {
        val corrupt = tmp.newFile("target-bar.json").apply { writeText("{") }
        val store = DeckStore(corrupt)

        assertNull(store.restore("bar"))
        store.save(state, "bar")

        val kept = tmp.root.listFiles { f -> f.name.startsWith("target-bar.json.unreadable-") }.orEmpty()
        assertEquals("copies kept aside: ${kept.toList()}", 1, kept.size)
        assertEquals("{", kept.single().readText())
        assertEquals(state, store.restore("bar"))
    }

    @Test
    fun `a queue that cannot be written does not stop the deck`() {
        DeckStore(File(tmp.root, "no/such/dir/x.json")).save(state, "bar")
    }

    @Test
    fun `saving again replaces the queue, so a restart sees the last one`() {
        val file = File(tmp.root, "target-bar.json")
        val store = DeckStore(file)

        store.save(state, "bar")
        store.save(state.copy(volume = 80, entries = emptyList()), "bar")

        assertEquals(80, store.restore("bar")?.volume)
        assertEquals(0, store.restore("bar")?.entries?.size)
    }

    private val broken = listOf(BrokenOffPlace("a", 2_400_000, askedMs = 600_000), BrokenOffPlace("b", 90_000))

    @Test
    fun `the places where sounds broke off come back beside the queue`() {
        val store = DeckStore(File(tmp.root, "target-bar.json"))

        store.save(state, "bar", DeckExtras(broken))

        assertEquals(state, store.restore("bar"))
        assertEquals(broken, store.extras("bar").brokenOff)
    }

    @Test
    fun `an older server, which knows nothing of those places, still reads the whole queue`() {
        val file = File(tmp.root, "target-bar.json")

        DeckStore(file).save(state, "bar", DeckExtras(broken))

        assertEquals(state, TargetsJson.decodeFromString(TargetState.serializer(), file.readText()))
    }

    @Test
    fun `an older file has no such places, and neither has a missing one`() {
        val file = File(tmp.root, "target-bar.json")
        file.writeText(TargetsJson.encodeToString(TargetState.serializer(), state))

        assertEquals(state, DeckStore(file).restore("bar"))
        assertEquals(emptyList<BrokenOffPlace>(), DeckStore(file).extras("bar").brokenOff)
        assertEquals(emptyList<BrokenOffPlace>(), DeckStore(File(tmp.root, "none.json")).extras("bar").brokenOff)
    }

    @Test
    fun `places that cannot be read are left out, and the queue is not lost with them`() {
        val good = """{"itemId":"b","placeMs":90000}"""
        val damaged = mapOf(
            "null" to 0,
            "7" to 0,
            """{"a":1}""" to 0,
            """[{"itemId":"a"},$good,"x",{"itemId":"c","placeMs":"soon"}]""" to 1,
        )
        for ((field, kept) in damaged) {
            val file = File(tmp.root, "target-bar.json")
            val queue = TargetsJson.encodeToString(TargetState.serializer(), state)
            file.writeText(queue.dropLast(1) + ""","brokenOff":$field}""")

            assertEquals("the queue beside $field", state, DeckStore(file).restore("bar"))
            assertEquals("the places in $field", kept, DeckStore(file).extras("bar").brokenOff.size)
        }
    }

    @Test
    fun `the phones that queued the items come back, and an older file names none`() {
        val file = File(tmp.root, "target-bar.json")
        val phones = mapOf("a" to "phone-1")

        DeckStore(file).save(state, "bar", DeckExtras(broken, phones))
        assertEquals(phones, DeckStore(file).extras("bar").phones)
        assertEquals(broken, DeckStore(file).extras("bar").brokenOff)
        assertEquals(state, DeckStore(file).restore("bar"))

        DeckStore(file).save(state, "bar")
        assertEquals(emptyMap<String, String>(), DeckStore(file).extras("bar").phones)
    }

    private val starts = listOf(
        StartPlace("a", sentMs = 720_000, sentBy = "My phone", nextMs = 840_000, own = true, beganMs = 720_000),
        StartPlace("b", nextMs = 60_000),
    )

    @Test
    fun `the places items start at come back, and an older server still reads the whole queue`() {
        val file = File(tmp.root, "target-bar.json")

        DeckStore(file).save(state, "bar", DeckExtras(broken, startPlaces = starts))

        assertEquals(starts, DeckStore(file).extras("bar").startPlaces)
        assertEquals(broken, DeckStore(file).extras("bar").brokenOff)
        assertEquals(state, TargetsJson.decodeFromString(TargetState.serializer(), file.readText()))
        DeckStore(file).save(state, "bar")
        assertEquals(emptyList<StartPlace>(), DeckStore(file).extras("bar").startPlaces)
    }

    @Test
    fun `places to start at that cannot be read leave the queue and the rest`() {
        val file = File(tmp.root, "target-bar.json")
        val queue = TargetsJson.encodeToString(TargetState.serializer(), state)
        file.writeText(queue.dropLast(1) + ""","phones":{"a":"phone-1"},"startPlaces":[{"nextMs":"soon"}]}""")

        assertEquals(state, DeckStore(file).restore("bar"))
        assertEquals(mapOf("a" to "phone-1"), DeckStore(file).extras("bar").phones)
        assertEquals(emptyList<StartPlace>(), DeckStore(file).extras("bar").startPlaces)
    }

    @Test
    fun `phones that cannot be read leave the queue and the other places`() {
        val file = File(tmp.root, "target-bar.json")
        val queue = TargetsJson.encodeToString(TargetState.serializer(), state)
        file.writeText(queue.dropLast(1) + ""","brokenOff":[{"itemId":"b","placeMs":90000}],"phones":[7]}""")

        assertEquals(state, DeckStore(file).restore("bar"))
        assertEquals(1, DeckStore(file).extras("bar").brokenOff.size)
        assertEquals(emptyMap<String, String>(), DeckStore(file).extras("bar").phones)
    }
}
