package com.dewijones92.totum.cli.serve.tasks

import com.dewijones92.totum.data.digest.TranscriptText
import com.dewijones92.totum.data.transcript.Cue
import java.util.Random

internal data class SaidAt(val block: Int, val lateInBlock: Boolean, val words: String)

internal class InventedProgramme(
    val title: String,
    val blocks: Int,
    private val talk: SmallTalk,
    private val said: List<SaidAt>,
) {
    val durationSec: Int get() = blocks * BLOCK_SEC

    fun cues(): List<Cue> {
        val random = Random(blocks.toLong())
        return (0 until blocks).flatMap { block ->
            val lines = MutableList(LINES) { talk.sentence(random) }
            said.filter { it.block == block }.forEach { lines[if (it.lateInBlock) LINES - 1 else 0] = it.words }
            lines.mapIndexed { i, line ->
                val startMs = (block * BLOCK_SEC + i * LINE_SEC) * MS
                Cue(startMs, startMs + LINE_SEC * MS, line)
            }
        }
    }

    private companion object {
        const val BLOCK_SEC = 20
        const val LINE_SEC = 4
        const val LINES = BLOCK_SEC / LINE_SEC
        const val MS = 1000L
    }
}

internal class SmallTalk(
    private val people: List<String>,
    private val acts: List<String>,
    private val things: List<String>,
    private val ends: List<String>,
) {
    private val openers = listOf("so", "and then", "you know,", "well,", "honestly,", "at that point", "right, and")

    fun sentence(random: Random): String =
        listOf(openers, people, acts, things, ends).joinToString(" ") { it[random.nextInt(it.size)] }
}

internal data class InventedQuestion(
    val programme: InventedProgramme,
    val question: String,
    val rightAnswer: String?,
    val heardAt: String? = null,
    val said: String = rightAnswer.orEmpty(),
) {
    fun sent(): String = TranscriptText.forQuestion(TranscriptText.blocks(programme.cues()), question)
}

internal object InventedProgrammes {

    private val yard = SmallTalk(
        people = listOf("my neighbour", "the old owner", "our joiner", "a friend from the yard", "my sister", "we"),
        acts = listOf("kept measuring", "talked about", "sanded", "spent a week on", "took photos of", "went back to"),
        things = listOf(
            "the ribs", "the deck boards", "the hatch", "the rudder", "the cabin door", "the wood for the rail",
            "the paint on the hull", "the tiller", "the lockers", "the mast step",
        ),
        ends = listOf(
            "before the rain came", "while the kettle boiled", "and nobody minded", "which took ages",
            "in the big shed", "on a cold Tuesday", "with the radio on", "as you can imagine", "for the boat",
            "under the boat",
        ),
    )

    private val apiary = SmallTalk(
        people = listOf("my uncle", "the woman at the club", "our mentor", "a farmer up the lane", "my brother", "we"),
        acts = listOf("kept checking", "talked about", "cleaned", "spent a week on", "wrote down", "went back to"),
        things = listOf(
            "the hives", "the honey", "the smoker", "the frames", "the queen", "the lids", "the gloves", "the clover",
            "the bees by the wall", "the wax",
        ),
        ends = listOf(
            "before the rain came", "while the kettle boiled", "and nobody minded", "which took ages", "by the hedge",
            "on a warm Tuesday", "with the radio on", "as you can imagine", "that summer", "for the bees",
        ),
    )

    private val firstHive = InventedProgramme(
        "The Hedge Hour: starting with one hive",
        60,
        apiary,
        listOf(SaidAt(9, true, "and we paid forty two pounds for that first hive, and it leaked")),
    )
    private val keel = InventedProgramme(
        "Yard Talk: laying a new keel",
        300,
        yard,
        listOf(
            SaidAt(60, false, "we looked at epoxy for the keel and decided against it"),
            SaidAt(148, true, "in the end we chose resorcinol glue for the keel because it lasts"),
        ),
    )
    private val deck = InventedProgramme(
        "Yard Talk: three winters on one boat",
        552,
        yard,
        listOf(
            SaidAt(36, true, "it was a retired cooper called Halloran who taught us to steam the wood for the boat"),
            SaidAt(210, true, "for a while the plan was to paint the boat deck white, that was my idea"),
            SaidAt(504, true, "so the colour we painted the boat deck in the end was pale green, white blinded us"),
        ),
    )
    private val summers = InventedProgramme(
        "The Hedge Hour: ten summers of bees, the long one",
        810,
        apiary,
        listOf(
            SaidAt(402, true, "the bees filled nineteen frames of honey in that first summer, nineteen"),
            SaidAt(530, false, "the second summer the bees filled twenty four frames of honey"),
        ),
    )
    private val marathon = InventedProgramme(
        "Yard Talk: the charity marathon, uncut",
        1260,
        yard,
        listOf(
            SaidAt(300, false, "the old engine cost eight hundred and it never ran twice"),
            SaidAt(1173, true, "the new engine cost three thousand one hundred, and the boat still rolled"),
        ),
    )

    val all: Map<String, InventedQuestion> = linkedMapOf(
        "20-minutes-early" to
            InventedQuestion(firstHive, "What did they pay for the first hive?", "forty two pounds", "3:00"),
        "just-over-the-limit-middle" to
            InventedQuestion(keel, "Which glue did they choose for the keel?", "resorcinol", "49:20"),
        "3-hours-early-common-words" to InventedQuestion(
            deck,
            "Who taught them to steam the wood for the boat?",
            "a retired cooper called Halloran",
            "12:00",
        ),
        "3-hours-late-common-words" to
            InventedQuestion(deck, "What colour did they paint the boat deck in the end?", "pale green", "2:48:00"),
        "3-hours-late-other-words" to InventedQuestion(
            deck,
            "Which shade did they pick for the top of the vessel?",
            "pale green",
            "2:48:00",
        ),
        "4-hours-middle-common-words" to InventedQuestion(
            summers,
            "How many frames of honey did the bees fill in the first summer?",
            "nineteen",
            "2:14:00",
        ),
        "4-hours-not-answered" to
            InventedQuestion(summers, "What do they say about selling the honey of their bees in Norway?", null),
        "7-hours-late" to
            InventedQuestion(marathon, "How much did the new engine cost?", "three thousand one hundred", "6:31:00"),
        "7-hours-what-is-it-about" to InventedQuestion(
            marathon,
            "What is this about?",
            "people talking for hours about repairing an old boat in a yard",
        ),
        "7-hours-not-answered" to
            InventedQuestion(marathon, "Did the boat ever sink?", null),
    )
}
