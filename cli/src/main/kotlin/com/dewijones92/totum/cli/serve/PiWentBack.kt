package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity
import java.io.File
import java.io.IOException

internal class PiWentBack(private val note: File, private val running: String) {
    private var said: String? = null

    fun current(): List<HomeProblem> {
        val line = read() ?: return emptyList()
        val (bad, backTo) = WENT_BACK.matchEntire(line)?.destructured ?: run {
            say("dewidebug ${note.name} is not two releases, so nothing is shown (${line.length} characters)")
            return emptyList()
        }
        if (backTo != running) {
            say("dewidebug ${note.name} says $bad went back to $backTo, but this is $running, so nothing is shown")
            return emptyList()
        }
        say("dewidebug the Pi went back from $bad to $backTo; the phone is told")
        val text = "↩️ The Pi went back to $backTo: $bad did not work there. It takes the next release by itself"
        return listOf(HomeProblem("pi-went-back:$bad", HomeSeverity.WARNING, text))
    }

    private fun read(): String? = try {
        note.takeIf { it.isFile }?.readText()?.trim()
    } catch (e: IOException) {
        say("dewidebug ${note.name} could not be read (${e.javaClass.simpleName}), so nothing is shown")
        null
    }

    private fun say(what: String) {
        if (what != said) Diag.log("health", what)
        said = what
    }

    companion object {
        const val NOTE = "pi-went-back.txt"
        private val WENT_BACK = Regex("""(\d{1,9}\.\d{1,9}\.\d{1,9}) (\d{1,9}\.\d{1,9}\.\d{1,9})""")
    }
}
