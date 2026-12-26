package com.dewijones92.totum.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ATabletIsNeverCalledAPhoneTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val phone = Regex("""\bphone\b""", RegexOption.IGNORE_CASE)

    /** These mean another phone, or name a file of the documentation. */
    private val leftAlone = setOf("send_to_phone", "send_picker_none", "google_setup_body")

    private fun screen(smallestWidth: Int, width: Int): Resources {
        val configuration = Configuration(context.resources.configuration).apply {
            smallestScreenWidthDp = smallestWidth
            screenWidthDp = width
        }
        return context.createConfigurationContext(configuration).resources
    }

    private val onAPhone = screen(smallestWidth = 411, width = 411)
    private val onATablet = screen(smallestWidth = 800, width = 1280)

    private fun ids(kind: Class<*>): Map<String, Int> = kind.fields
        .filter { it.type == Int::class.javaPrimitiveType }
        .associate { it.name to it.getInt(null) }
        .filterValues { it ushr PACKAGE_SHIFT == OURS }

    private fun texts(resources: Resources): Map<String, String> =
        ids(R.string::class.java).mapValues { resources.getText(it.value).toString() } +
            ids(R.plurals::class.java).flatMap { (name, id) ->
                listOf(1, 2).map { "$name#$it" to resources.getQuantityText(id, it).toString() }
            }

    @Test
    fun everyTextThatSaysPhoneSaysTabletOnATabletAndNothingElseChanges() {
        val small = texts(onAPhone)
        val big = texts(onATablet)
        val sayPhone = small.filterValues { phone.containsMatchIn(it) }
        val expected = small.mapValues { (name, text) ->
            if (name.substringBefore('#') in leftAlone) {
                text
            } else {
                phone.replace(text) { if (it.value.first().isUpperCase()) "Tablet" else "tablet" }
            }
        }

        assertTrue("the texts were read: only ${sayPhone.size} say phone", sayPhone.size > TEXTS_THAT_SAY_PHONE)
        assertEquals("a phone is never called a tablet", emptySet<String>(), small.filterValues { "tablet" in it }.keys)
        assertEquals(expected, big)
        assertEquals(leftAlone, big.filterValues(phone::containsMatchIn).keys.map { it.substringBefore('#') }.toSet())
    }

    @Test
    fun halfOfALandscapeTabletIsStillATabletAndAThirdOfItIsNot() {
        fun word(smallestWidth: Int) = screen(smallestWidth, smallestWidth).getString(R.string.device_word)

        assertEquals("tablet", word(HALF_OF_1280))
        assertEquals("phone", word(THIRD_OF_1280))
    }

    private companion object {
        const val PACKAGE_SHIFT = 24
        const val OURS = 0x7f
        const val TEXTS_THAT_SAY_PHONE = 100
        const val HALF_OF_1280 = 632
        const val THIRD_OF_1280 = 416
    }
}
