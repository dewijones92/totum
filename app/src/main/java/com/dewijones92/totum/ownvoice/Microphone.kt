package com.dewijones92.totum.ownvoice

sealed interface Heard {
    class Sound(val samples: ShortArray) : Heard
    data object TakenAway : Heard
    data object NotThere : Heard
}

interface Microphone {
    val allowed: Boolean
    suspend fun listen(enough: () -> Boolean): Heard
}

object NoMicrophone : Microphone {
    override val allowed: Boolean = false
    override suspend fun listen(enough: () -> Boolean): Heard = Heard.NotThere
}
