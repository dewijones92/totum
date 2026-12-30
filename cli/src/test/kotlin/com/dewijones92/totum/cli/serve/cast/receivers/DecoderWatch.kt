package com.dewijones92.totum.cli.serve.cast.receivers

/** What became of the emulator's own video decoder. It crashes now and then, whatever plays (ADR 299). */
internal enum class Decoder { RAN_ON, CRASHED, UNKNOWN }

internal interface DecoderWatch {
    fun begin()
    fun sinceThen(): Decoder
}

internal object NoEmulator : DecoderWatch {
    override fun begin() = Unit
    override fun sinceThen() = Decoder.RAN_ON
}

/** Writes a mark into Android's log first. While the mark is still there, no line after it can have been lost. */
internal class EmulatorDecoder : DecoderWatch {
    private var marks = 0
    private var mark = ""

    override fun begin() {
        mark = "step ${++marks} begins"
        said("adb", "shell", "log", "-t", TAG, "'$mark'")
    }

    override fun sinceThen() = decoderSince(mark, said("adb", "logcat", "-d", "-s", "$TAG:I", "CCodec:E"))

    private companion object {
        const val TAG = "totum-bench"
    }
}

private val DIED = Regex("""Codec2 component "c2\.goldfish\.\S+" died""")

internal fun decoderSince(mark: String, log: String): Decoder {
    val lines = log.lines()
    val began = lines.indexOfLast { mark in it }
    return when {
        began < 0 -> Decoder.UNKNOWN
        lines.drop(began).any(DIED::containsMatchIn) -> Decoder.CRASHED
        else -> Decoder.RAN_ON
    }
}

/**
 * What is wrong with a step, or null. Only a step that is wrong, and in which the emulator's decoder crashed, is done
 * again, and only once: a file of ours that kills the decoder each time stays red.
 */
internal fun onceMoreAfterACrash(
    decoder: DecoderWatch,
    doneAgain: (why: String) -> Unit,
    step: (again: Boolean) -> String?,
): String? {
    decoder.begin()
    val wrong = step(false) ?: return null
    return when (decoder.sinceThen()) {
        Decoder.RAN_ON -> wrong
        Decoder.UNKNOWN ->
            "$wrong (unknown whether the emulator's decoder crashed: its log no longer reaches back that far)"
        Decoder.CRASHED -> {
            doneAgain(wrong)
            decoder.begin()
            step(true)?.let { second ->
                val inThisToo = if (decoder.sinceThen() == Decoder.CRASHED) " and in this one" else ""
                "$second (the second try: the emulator's decoder crashed in the first$inThisToo)"
            }
        }
    }
}

internal fun wrongWithTheMove(fromMs: Long, toMs: Long?, inMs: Long): String? = when {
    toMs == null -> "it no longer plays: it was at ${fromMs}ms, and ${inMs}ms later it has no place"
    toMs - fromMs !in inMs / 2..inMs * 2 -> "it stands: moved ${toMs - fromMs}ms in ${inMs}ms from ${fromMs}ms"
    else -> null
}
