package com.dewijones92.totum.data.labels

import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Voices
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every rule against invented items that a helper labelled without seeing the rules (ADR 343). */
class LabelRulesExamTest {
    private class Example(json: JsonObject) {
        private val clip = json.getValue("clip").jsonPrimitive.booleanOrNull == true
        private val several = json.text("voices") == "several"
        private val fullId = json.text("fullId")
        private val fullAtMs = json["fullAtSeconds"]?.jsonPrimitive?.longOrNull?.times(1_000)
        val words = MakersWords(
            id = MediaItemId(json.getValue("id").jsonPrimitive.content),
            title = json.getValue("title").jsonPrimitive.content,
            description = json.text("description"),
            maker = json.text("channel"),
            people = json.getValue("people").jsonArray.map(JsonElement::jsonObject)
                .map { NamedPerson(it.getValue("name").jsonPrimitive.content, it.text("role").orEmpty()) },
            isTrailer = json.text("episodeType") == "trailer",
        )

        fun agreesWith(said: Said): Boolean {
            val cut = said.clip as? Clip.Of
            val clipRight = cut == null || clip && (cut.fullId == null || cut.fullId?.value == fullId) &&
                (cut.atMs == null || cut.atMs == fullAtMs)
            return clipRight && (said.voices != Voices.SEVERAL || several)
        }

        private fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.contentOrNull
    }

    private class Score(val right: Int, val said: Int)

    private fun examples(set: String): List<Example> {
        val text = checkNotNull(javaClass.getResource("/labels/made-up-$set.json")).readText()
        return Json.parseToJsonElement(text).jsonArray.map { Example(it.jsonObject) }
    }

    private fun scores(vararg sets: String): Map<LabelRule, Score> {
        val all = sets.flatMap(::examples)
        return LabelRule.entries.associateWith { rule ->
            val said = all.mapNotNull { one -> LabelJudge.found(one.words)[rule]?.let(one::agreesWith) }
            Score(said.count { it }, said.size)
        }.also { scores ->
            scores.forEach { (rule, one) -> println("labels ${sets.toList()} $rule: ${one.right} of ${one.said}") }
        }
    }

    @Test
    fun `a rule that reaches a screen is right 95 times in 100 on examples written after it`() {
        val afterTheLastChange = scores("f")
        val together = scores("c", "d", "f")
        LabelRule.entries.filter { it.shown }.forEach { rule ->
            val score = afterTheLastChange.getValue(rule).takeIf { it.said >= ENOUGH } ?: together.getValue(rule)
            assertTrue("$rule spoke only ${score.said} time(s)", score.said >= ENOUGH)
            assertTrue("$rule: ${score.right} of ${score.said}", score.right * 100 >= score.said * WANTED)
        }
    }

    @Test
    fun `the link to the whole one is under the bar on the last set and so says nothing`() {
        val link = scores("d").getValue(LabelRule.LINK_TO_THE_WHOLE)
        assertTrue("${link.right} of ${link.said}", link.right * 100 < link.said * WANTED)
        assertEquals(emptyList<Example>(), examples("d").filter { example -> example.hasAFullOne() })
    }

    private fun Example.hasAFullOne() =
        LabelJudge.judge(words).values.any { (it.clip as? Clip.Of)?.fullId != null }

    /** The terms were fixed before the set was written (ADR 343): one sitting, whatever it says. */
    @Test
    fun `the link that something was taken from is shown only if it passed its one sitting`() {
        val sat = scores("e").getValue(LabelRule.TAKEN_FROM_A_LINK)
        val passed = sat.said >= ENOUGH_FOR_THE_ONE_SITTING && sat.right * 100 >= sat.said * WANTED
        assertEquals("${sat.right} of ${sat.said}", passed, LabelRule.TAKEN_FROM_A_LINK.shown)
    }

    @Test
    fun `what a screen shows is wrong in no set, but for the one mistake that is known`() {
        val wrong = listOf("a", "b", "c", "d", "e", "f").flatMap { set ->
            examples(set).filterNot { LabelJudge.judge(it.words).values.all(it::agreesWith) }
                .map { "$set ${it.words.id.value}" }
        }
        assertEquals(listOf(AN_AUTHOR_LONG_DEAD_IS_THE_GUEST), wrong)
    }

    private companion object {
        /** The feed itself calls the author of an old book the guest, and one person talks about them (ADR 343). */
        const val AN_AUTHOR_LONG_DEAD_IS_THE_GUEST = "e episode-e11"
        const val WANTED = 95
        const val ENOUGH = 8
        const val ENOUGH_FOR_THE_ONE_SITTING = 40
    }
}
