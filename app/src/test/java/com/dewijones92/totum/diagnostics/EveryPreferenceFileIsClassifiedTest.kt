package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.data.diagnostics.PreferenceFiles
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** A new preference file goes in `KEPT` or `CREDENTIALS` of [PreferenceFiles]. Until then no dump holds it. */
class EveryPreferenceFileIsClassifiedTest {

    private val sources: List<Source> = listOf(
        "src/main/java",
        "../core/playback/src/main/kotlin",
        "../core/database/src/main/kotlin",
        "../lib/ytdlp-chaquopy/src/main/kotlin",
    ).flatMap { root ->
        File(root).walkTopDown().filter { it.extension == "kt" }.map { Source(it.name, it.readText()) }
    }.filter { it.opened.isNotEmpty() }

    private class Source(val file: String, val code: String) {
        val opened: List<String> =
            (OPENS.findAll(code) + HELPERS.findAll(code)).map { it.groupValues[1].trim() }.toList()

        /** The name an argument stands for: written there, or given to a constant or a default in the same file. */
        fun nameOf(argument: String, steps: Int = MOST_STEPS): String? {
            LITERAL.find(argument)?.let { return it.groupValues[1] }
            if (steps == 0 || !argument.matches(WORD)) return null
            val given = Regex("""\b$argument\b(?:\s*:\s*String)?\s*=\s*("?[\w-]+)""").find(code) ?: return null
            return nameOf(given.groupValues[1], steps - 1)
        }
    }

    @Test
    fun `every preference file the app opens is either kept in a dump or left out as a credential file`() {
        val names = sources.flatMap { source ->
            source.opened.mapNotNull { source.nameOf(it) } +
                TOTUM_NAMES.findAll(source.code).map { it.groupValues[1] }
        }.toSet()

        assertEquals("in neither list", emptyList<String>(), names.filterNot(PreferenceFiles::isClassified).sorted())
        assertEquals("kept, but nothing opens it", emptyList<String>(), (PreferenceFiles.KEPT - names).sorted())
    }

    @Test
    fun `only the two places that are handed a name open a file whose name cannot be read here`() {
        val unread = sources.flatMap { source ->
            source.opened.filter { source.nameOf(it) == null }.map { "${source.file}: $it" }
        }

        assertEquals(listOf("JsonPrefs.kt: name", "StateDumpSource.kt: name"), unread.sorted())
    }

    private companion object {
        const val MOST_STEPS = 3
        val OPENS = Regex("""getSharedPreferences\(\s*([^,]+),""")
        val HELPERS = Regex("""(?<!class )JsonPrefs\([^,]+,\s*([^,]+),""")
        val LITERAL = Regex("^\"([\\w-]+)")
        val WORD = Regex("""\w+""")
        val TOTUM_NAMES = Regex("\"(totum_[a-z0-9_]+)[\"$]")
    }
}
