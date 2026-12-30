package com.dewijones92.totum.cli.serve.power

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.delay

/** What is known after a device was asked to switch off. */
internal sealed interface OffAnswer {
    data object Off : OffAnswer

    /** It took the request, and nothing says whether it is off. */
    data object Asked : OffAnswer

    data class Failed(val why: String) : OffAnswer

    companion object {
        val NO_WAY = Failed("Totum has no way to switch it off")
    }
}

internal interface PowerOff {
    val name: String
    val available: Boolean get() = true

    /** See [DevicePower.offWaits]. */
    fun offWaits(waits: Boolean) = Unit

    suspend fun run(): OffAnswer
}

/** Asks in the [first] way, and in the [second] when that did not switch it off for certain. */
internal class OffInTwoWays(
    private val label: String,
    private val first: PowerOff,
    private val second: PowerOff,
    private val isOff: suspend () -> Boolean?,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val clock: () -> Long = System::currentTimeMillis,
) : PowerOff {
    override val name: String get() = "${first.name}, then ${second.name}"

    override val available: Boolean get() = first.available

    override suspend fun run(): OffAnswer {
        val answer = first.run()
        if (answer == OffAnswer.Off) return answer
        if (isOff() == true) {
            Diag.log("cast-target", "$label: ${first.name} answered $answer, and it is off all the same")
            return OffAnswer.Off
        }
        Diag.log("cast-target", "$label: ${first.name} answered $answer; now trying ${second.name}")
        val again = second.run()
        return if (again is OffAnswer.Failed) bothFailed(answer, again) else confirmed()
    }

    private fun bothFailed(answer: OffAnswer, again: OffAnswer.Failed): OffAnswer = when (answer) {
        is OffAnswer.Failed -> OffAnswer.Failed("${answer.why}; ${second.name}: ${again.why}")
        else -> answer
    }

    private suspend fun confirmed(): OffAnswer {
        val began = clock()
        var seen: Boolean?
        do {
            pause(LOOK_EVERY_MS)
            seen = isOff()
        } while (seen != true && clock() - began < LOOK_FOR_MS)
        Diag.log("cast-target", "$label: ${clock() - began}ms after ${second.name}, off=${seen ?: "not known"}")
        return when (seen) {
            true -> OffAnswer.Off
            false -> OffAnswer.Failed("it was asked in two ways and says it is still on")
            null -> OffAnswer.Asked
        }
    }

    private companion object {
        const val LOOK_EVERY_MS = 1_000L
        const val LOOK_FOR_MS = 8_000L
    }
}
