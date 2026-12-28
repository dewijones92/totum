package com.dewijones92.totum.tv

import java.util.concurrent.CopyOnWriteArraySet

internal class AvoidedDecoders {
    private data class Avoided(val kind: String, val decoder: String)

    private val sounds = CopyOnWriteArraySet<Avoided>()
    private val pictures = CopyOnWriteArraySet<Avoided>()

    fun aNewLoad() = pictures.clear()

    fun avoid(kind: String, decoder: String): Boolean = among(kind).add(Avoided(kind, decoder))

    fun avoids(kind: String, decoder: String): Boolean = Avoided(kind, decoder) in among(kind)

    fun avoidsAnyFor(kind: String?): Boolean = kind != null && among(kind).any { it.kind == kind }

    private fun among(kind: String) = if (kind.startsWith("audio/")) sounds else pictures

    companion object {
        const val PASSED_ON = "passed on to what the TV is plugged into"
    }
}
