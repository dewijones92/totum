package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZhuyinTest {
    @Test
    fun `it is written as a schoolbook writes it`() {
        val known = mapOf(
            "yú" to "ㄩˊ",
            "xióng" to "ㄒㄩㄥˊ",
            "qīngwā" to "ㄑㄧㄥ ㄨㄚ",
            "húdié" to "ㄏㄨˊ ㄉㄧㄝˊ",
            "zhíshēngjī" to "ㄓˊ ㄕㄥ ㄐㄧ",
            "jiùhùchē" to "ㄐㄧㄡˋ ㄏㄨˋ ㄔㄜ",
            "gútou" to "ㄍㄨˊ ˙ㄊㄡ",
            "èr" to "ㄦˋ",
            "ěrduo" to "ㄦˇ ˙ㄉㄨㄛ",
            "wǔ" to "ㄨˇ",
            "lǜ" to "ㄌㄩˋ",
            "shuǐ" to "ㄕㄨㄟˇ",
            "píngguǒ" to "ㄆㄧㄥˊ ㄍㄨㄛˇ",
            "jiǎotàchē" to "ㄐㄧㄠˇ ㄊㄚˋ ㄔㄜ",
            "yǎnjīng" to "ㄧㄢˇ ㄐㄧㄥ",
            "sì" to "ㄙˋ",
            "dànánguā" to "ㄉㄚˋ ㄋㄢˊ ㄍㄨㄚ",
            "xiǎonánguā" to "ㄒㄧㄠˇ ㄋㄢˊ ㄍㄨㄚ",
        )
        assertEquals(known, known.mapValues { (pinyin, _) -> Zhuyin.of(pinyin) })
    }

    @Test
    fun `every word has one syllable for each character, and all of them are written`() {
        Words.clips.filter { it.language == Language.MANDARIN }.forEach { clip ->
            val characters = Words.written(clip)
            val syllables = Reading.ZHUYIN.of(clip)!!.split(' ')
            assertEquals("$characters $syllables", characters.length, syllables.size)
            assertTrue("$characters $syllables", syllables.joinToString("").all { it in 'ㄅ'..'ㄩ' || it in "ˊˇˋ˙" })
        }
    }
}
