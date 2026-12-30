package com.dewijones92.totum.polite

import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.toldToWait

/** Slows down as far as YouTube asked. [said] is all that yt-dlp said: the 429 may stand far from its end. */
fun heedRefusal(what: String, said: String, gate: PoliteGate, botBackOff: BotBackOff) {
    when {
        toldToWait(said) -> {
            Diag.log("polite", "dewidebug $what was told to wait by YouTube: ${said.take(SAID_CHARS)}")
            botBackOff.refused(what)
        }
        TOO_MANY.containsMatchIn(said) -> gate.tooManyRequests(what, retryAfterMs = null)
    }
}

private const val SAID_CHARS = 300
private val TOO_MANY = Regex("""HTTP Error 429|Too Many Requests""", RegexOption.IGNORE_CASE)
