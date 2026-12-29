package com.dewijones92.totum.cli.serve.cast.receivers

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

@RunWith(Parameterized::class)
class ReceiverMatrixTest(private val name: String) {

    private val kind = Kind.valueOf(name)
    private var never: String? = null
    private var nextNever: String? = null

    @Before
    fun aReceiverIsHere() = assumeTrue("no receiver was started for this", System.getenv(RECEIVER) != null)

    @After
    fun stop() {
        if (System.getenv(RECEIVER) != null) bench.stop()
    }

    @Test
    fun `the receiver does with it what the matrix says`() {
        say("== ${receiver.name}: ${kind.label}")
        val surprises = mutableListOf<String>()
        val cells = Step.entries.map { step -> if (step.appliesTo(kind)) cellOf(step, surprises) else "➖" }
        File(out, "table.md").appendText("| ${kind.label} | ${cells.joinToString(" | ")} |\n")
        assertEquals("${receiver.name}, ${kind.label}", emptyList<String>(), surprises)
    }

    private fun cellOf(step: Step, surprises: MutableList<String>): String {
        val wrong = whatIsWrong(step)
        val gap = receiver.gaps.firstOrNull { it.covers(kind, step) }
        val known = if (gap == null) "" else " [known gap: ${gap.why}]"
        say("=> ${kind.name} ${step.name}: ${wrong ?: "works"}$known [sent as: ${bench.wayThatPlays()}]")
        return when {
            wrong == null && gap == null -> "✅"
            wrong != null && gap != null -> "🟡"
            wrong == null -> "🎉".also { surprises += "${step.label} works now: take its gap out (${gap?.why})" }
            else -> "❌".also { surprises += "${step.label}: $wrong" }
        }
    }

    private fun whatIsWrong(step: Step): String? {
        val already = when (step) {
            in ON_THE_SAME_ITEM -> never
            Step.END, Step.QUEUE -> nextNever
            else -> null
        }
        val wrong = already ?: onceMoreAfterACrash(receiver.decoder, { tellOfASecondTry(step, it) }) { again ->
            (if (again) broughtBack(step) else null) ?: bench.tried(kind, step)
        }
        if (step == Step.START) never = wrong?.let { "it never started: $it" }
        if (step == Step.NEXT) nextNever = wrong?.let { "the next one never started: $it" }
        return wrong
    }

    /** These steps go on with what already plays, and a crash has taken that away. */
    private fun broughtBack(step: Step): String? = when (step) {
        Step.SEEK, Step.PAUSE -> bench.tried(kind, Step.START)
        Step.END -> bench.tried(kind, Step.NEXT)
        else -> null
    }

    private fun tellOfASecondTry(step: Step, wrong: String) {
        val told = "the emulator's own video decoder crashed, so this was done once more. The first time: $wrong"
        say("=> ${kind.name} ${step.name}: $told")
        doneAgain += "${kind.label}, ${step.label}: $told"
    }

    companion object {
        private const val RECEIVER = "TOTUM_RECEIVER"
        private val ON_THE_SAME_ITEM = setOf(Step.KEPT_PLACE, Step.SEEK, Step.PAUSE)
        private val doneAgain = mutableListOf<String>()
        private val began = System.currentTimeMillis()
        private val out by lazy { File(wanted("TOTUM_RECEIVER_OUT")).also { it.mkdirs() } }
        private val receiver by lazy { receiverNamed(wanted(RECEIVER)) }
        private val bench by lazy {
            Diag.sink = Diag.Sink { _, tag, message, error -> say("      $tag $message ${error ?: ""}") }
            File(out, "table.md").writeText(
                "| ${receiver.name} | ${Step.entries.joinToString(" | ") { it.label }} |\n" +
                    "|---|${Step.entries.joinToString("") { "---|" }}\n",
            )
            Bench(receiver, File(wanted("TOTUM_RECEIVER_MEDIA")), out)
        }

        private fun say(line: String) = synchronized(out) {
            File(out, "report.txt")
                .appendText("%6.1f %s\n".format((System.currentTimeMillis() - began) / 1000.0, line))
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun kinds(): List<String> = Kind.entries.map { it.name }

        @JvmStatic
        @AfterClass
        fun saysWhy() {
            if (System.getenv(RECEIVER) == null) return
            val notes = receiver.gaps.map { "- 🟡 ${it.why}" } + doneAgain.map { "- 🔁 $it" }
            File(out, "table.md").appendText("\n${notes.joinToString("\n")}\n")
        }
    }
}
