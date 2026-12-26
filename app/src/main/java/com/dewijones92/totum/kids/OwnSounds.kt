package com.dewijones92.totum.kids

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

interface OwnSounds {
    val kept: StateFlow<Set<Clip>>
    fun soundOf(clip: Clip): File?
}

object NoOwnSounds : OwnSounds {
    override val kept: StateFlow<Set<Clip>> = MutableStateFlow(emptySet())
    override fun soundOf(clip: Clip): File? = null
}
