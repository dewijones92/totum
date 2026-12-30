package com.dewijones92.totum.cli.serve.family

import com.dewijones92.totum.data.family.FamilyAnswer
import com.dewijones92.totum.data.family.FamilyAsk
import com.dewijones92.totum.data.family.FamilyListen
import com.dewijones92.totum.data.family.FamilyLook
import com.dewijones92.totum.data.family.FamilyTold
import com.dewijones92.totum.data.family.SealedState

/**
 * Whether what a device sends has the shape that Totum gives it. The room for letters counts their characters only, so
 * everything around them has to be short, and few. It is logged too, so it has to be plain.
 */
internal object FamilyLimits {
    private const val MOST_PARTS = 64
    private const val MOST_LOOKED_AT = 40
    private val WORD = Regex("[A-Za-z0-9._-]{0,64}")

    fun allows(ask: FamilyAsk): Boolean =
        words(ask.kind, ask.once, ask.back, ask.piece?.letter) && ids(ask.to, ask.from) && few(ask.parts)

    fun allows(listen: FamilyListen): Boolean = ids(listen.me) && words(listen.once)

    fun allows(answer: FamilyAnswer): Boolean =
        ids(answer.me, answer.ask) && words(answer.once, answer.no) && few(answer.parts)

    fun allows(told: FamilyTold): Boolean =
        ids(told.me) && words(told.piece?.letter) && allows(told.now) && told.rows?.let(::allows) != false

    fun allows(look: FamilyLook): Boolean =
        look.devices.size <= MOST_LOOKED_AT && look.devices.all { ids(it.device) && words(it.holds) }

    private fun allows(state: SealedState) = words(state.once, state.mark) && few(state.parts)

    private fun ids(vararg all: String) = all.all { it.isNotEmpty() && WORD.matches(it) }

    private fun words(vararg all: String?) = all.all { it == null || WORD.matches(it) }

    private fun few(parts: List<String>) = parts.size <= MOST_PARTS
}
