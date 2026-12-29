package com.dewijones92.totum.kids

import kotlinx.coroutines.flow.MutableStateFlow

internal class SoundsInTurn<P : Any>(
    private val word: (Clip) -> P?,
    private val noise: (ShortArray) -> P?,
    private val ends: (P) -> Unit,
    private val saying: MutableStateFlow<Clip?>,
    private val sounding: MutableStateFlow<Boolean>,
) {
    private val waiting = ArrayDeque<Clip>()
    private var speaks: P? = null
    private var sounds: P? = null

    fun say(clips: List<Clip>, after: ShortArray?) {
        if (clips.isNotEmpty()) {
            waiting.clear()
            waiting += clips
        }
        if (after != null) {
            sounds?.let(ends)
            sounds = noise(after)
        }
        goesOn()
    }

    fun squeak(sound: ShortArray) {
        if (speaks == null && sounds == null) sounds = noise(sound)
        goesOn()
    }

    fun over(one: P) {
        when {
            one === speaks -> speaks = null
            one === sounds -> sounds = null
            else -> return
        }
        ends(one)
        goesOn()
    }

    fun stop() {
        waiting.clear()
        speaks?.let(ends)
        sounds?.let(ends)
        speaks = null
        sounds = null
        goesOn()
    }

    private fun goesOn() {
        when {
            speaks != null -> Unit
            sounds != null -> saying.value = null
            else -> next()
        }
        sounding.value = speaks != null || sounds != null
    }

    private fun next() {
        do {
            val clip = waiting.removeFirstOrNull()
            saying.value = clip
            speaks = clip?.let(word)
        } while (clip != null && speaks == null)
    }
}
