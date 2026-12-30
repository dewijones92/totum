package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.DeviceWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvFailureWordsTest {
    @Test
    fun `every failure says what, why and what helps, on both sides`() = TvFailure.Kind.entries.forEach { kind ->
        TvTeller.entries.forEach { by ->
            val said = TvFailure(kind, "HEVC 2160p").words(by)

            listOf(said.what, said.why, said.helps).forEach { assertTrue("$kind by $by: $said", it.isNotBlank()) }
            assertFalse("$kind: a why ends without its own full stop, $said", said.why.endsWith('.'))
        }
    }

    @Test
    fun `both sides name the same reason`() {
        val failure = TvFailure(TvFailure.Kind.SOUND, "DTS")

        assertEquals("it has no decoder for DTS", failure.words(TvTeller.THE_TV).why)
        assertEquals("it has no decoder for DTS", failure.words(TvTeller.THE_PHONE).why)
    }

    @Test
    fun `with no format told, it still says whether it is the picture or the sound`() {
        val picture = TvFailure(TvFailure.Kind.PICTURE).words(TvTeller.THE_PHONE)
        val sound = TvFailure(TvFailure.Kind.SOUND).words(TvTeller.THE_PHONE)

        assertEquals("it has no decoder for this kind of picture", picture.why)
        assertEquals("it has no decoder for this kind of sound", sound.why)
    }

    @Test
    fun `each side calls itself this one`() {
        val failure = TvFailure(TvFailure.Kind.NOT_REACHED)

        assertEquals("this TV could not fetch it", failure.words(TvTeller.THE_TV).what)
        assertEquals("the phone did not answer", failure.words(TvTeller.THE_TV).why)
        assertEquals("the TV could not fetch it", failure.words(TvTeller.THE_PHONE).what)
        assertEquals("this phone did not answer", failure.words(TvTeller.THE_PHONE).why)
    }

    @Test
    fun `what another app sent is never blamed on a phone`() = TvFailure.Kind.entries.forEach { kind ->
        val said = TvFailure(kind).words(TvTeller.THE_TV_ABOUT_ANOTHER_APP)

        listOf(said.what, said.why, said.helps).forEach(::callsItNoPhone)
    }

    @Test
    fun `a tablet calls itself a tablet, in every failure and in every refusal`() = try {
        DeviceWord.word = "tablet"

        val failures = TvFailure.Kind.entries.map { TvFailure(it).words(TvTeller.THE_PHONE) }
        failures.forEach { said -> listOf(said.what, said.why, said.helps).forEach(::callsItNoPhone) }
        TvRefusal.entries.forEach { callsItNoPhone(TotumTvControl.wordsFor(TvAnswer.No(it, waitS = 30))) }
        assertTrue(TotumTvControl.wordsFor(TvAnswer.No(TvRefusal.NOT_PAIRED)).startsWith("this tablet is not paired"))
    } finally {
        DeviceWord.word = DeviceWord.PHONE
    }

    private fun callsItNoPhone(words: String) =
        assertFalse(words, Regex("(this|the|your) phone").containsMatchIn(words))

    @Test
    fun `a failure of a later version is still told, with what the TV sent`() {
        val later = TvFailure.read("totum-tv:TOO_BRIGHT:4000 nits")

        assertEquals(TvFailure.Kind.OTHER, later.kind)
        assertTrue(later.words(TvTeller.THE_PHONE).why.contains("TOO_BRIGHT:4000 nits"))
    }
}
