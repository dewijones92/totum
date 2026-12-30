package com.dewijones92.totum.parts

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.library.LibraryPage
import com.dewijones92.totum.ui.library.columnsIn
import com.dewijones92.totum.ui.settings.SettingsRow
import com.dewijones92.totum.ui.settings.partsWithoutARow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TotumPartTest {
    private val res = File(System.getProperty("user.dir"), "src/main/res")

    @Test
    fun `the keys are what icons on home screens hold, so none ever changes`() {
        val keys = listOf(
            "clock", "alarms", "recorder", "ask", "on-this-phone", "karaoke", "jellyfin", "trip", "long-ones",
            "new-from-my-devices", "playlists", "subscriptions", "starred", "history", "stats", "phone-use",
            "work-apps", "bedtime", "exsurge", "account", "whats-new", "downloads", "kid-tv", "treat", "browser",
            "kids-corner",
        )
        assertEquals(keys, TotumPart.entries.map { it.key })
        keys.forEach { assertEquals(it, TotumPart.of(it)?.key) }
    }

    @Test
    fun `every page of the Library belongs to one part, so none can be forgotten`() {
        val pages = TotumPart.entries.mapNotNull { (it.opens as? PartOpens.Page)?.page }
        assertEquals("a page that two parts open", pages.distinct(), pages)
        assertEquals(LibraryPage.entries.toSet() - LibraryPage.HOME, pages.toSet())
    }

    @Test
    fun `every part has its own icon, in its own colour, also in one colour for a themed home screen`() {
        assertEquals(TotumPart.entries.size, TotumPart.entries.map { it.look.homeIcon }.distinct().size)
        val drawn = TotumPart.entries.groupBy { part ->
            Regex("""pathData="([^"]+)"""").findAll(File(res, "drawable/${drawable(part.look.icon)}.xml").readText())
                .joinToString { it.groupValues[1].filterNot { sign -> sign == ',' || sign.isWhitespace() } }
        }
        assertEquals("two parts with one drawing", emptyList<Any>(), drawn.values.filter { it.size > 1 })
        val colours = Regex("""name="(\w+)">#(\w+)<""").findAll(File(res, "values/part_colours.xml").readText())
            .associate { it.groupValues[1] to it.groupValues[2].toLong(16).toInt() }
        TotumPart.entries.forEach { part ->
            val icon = File(res, "drawable/${drawable(part.look.homeIcon)}.xml").readText()
            val colour = Regex("""<background android:drawable="@color/(\w+)"""").find(icon)?.groupValues?.get(1)
            assertEquals(part.key, part.look.colour.toArgb(), colours[colour])
            val layers = Regex("""@drawable/(\w+)""").findAll(icon).map { it.groupValues[1] }.toList()
            assertEquals(part.key, List(2) { drawable(part.look.icon) }, layers)
            assertTrue("${part.key} has no layer for themed icons", "<monochrome>" in icon)
        }
    }

    @Test
    fun `the settings search finds each part once`() {
        val rows = SettingsRow.entries.mapNotNull { it.part }
        assertEquals("a part with two rows", rows.distinct(), rows)
        assertEquals(TotumPart.entries.toSet(), (rows + partsWithoutARow).toSet())
        assertTrue((rows intersect partsWithoutARow.toSet()).isEmpty())
        TotumPart.entries.forEach { assertEquals(it.key, it.searchWords.lowercase(), it.searchWords) }
    }

    @Test
    fun `with the kid lock on only the kids' corner and the clock open`() {
        val open = TotumPart.entries.filter { answerTo(it.key, { true }, kidLocked = true) is PartAnswer.Opens }
        assertEquals(setOf(TotumPart.CLOCK, TotumPart.KIDS_CORNER), open.toSet())
        assertEquals(PartAnswer.Shut(TotumPart.STATS), answerTo("stats", { true }, kidLocked = true))
    }

    @Test
    fun `a key of a later Totum, none at all, and a part that is not set up here are refused`() {
        assertEquals(PartAnswer.Unknown, answerTo("time-machine", { true }, kidLocked = false))
        assertEquals(PartAnswer.Unknown, answerTo(null, { true }, kidLocked = false))
        assertEquals(PartAnswer.Unknown, answerTo("CLOCK", { true }, kidLocked = false))
        assertEquals(PartAnswer.NotHere(TotumPart.TRIP), answerTo("trip", { false }, kidLocked = false))
        assertEquals(PartAnswer.Opens(TotumPart.TRIP), answerTo("trip", { true }, kidLocked = false))
    }

    @Test
    fun `a phone shows four icons in a row, a tablet more, and the largest letters two`() {
        assertEquals(4, columnsIn(395.dp, fontScale = 1f))
        assertEquals(2, columnsIn(344.dp, fontScale = 2f))
        assertEquals(2, columnsIn(100.dp, fontScale = 1f))
        assertEquals(10, columnsIn(1264.dp, fontScale = 1f))
    }

    private fun drawable(id: Int): String =
        R.drawable::class.java.fields.single { it.getInt(null) == id }.name
}
