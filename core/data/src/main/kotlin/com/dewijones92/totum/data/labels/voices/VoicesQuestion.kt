package com.dewijones92.totum.data.labels.voices

import kotlinx.serialization.Serializable

/** What the phone asks the home server: only words out of a transcript, with nothing that says what they are from. */
@Serializable
public data class VoicesRequest(val text: String)

/** [version] is that of the question which was put to the AI, so that a better question can be asked again. */
@Serializable
public data class VoicesAnswer(val says: VoicesSaid, val version: Int)

@Serializable
public enum class VoicesSaid { SEVERAL, ONE, UNSURE }

public object VoicesQuestion {
    /** Raise it with every change of the prompt, or of which words are sent. */
    public const val VERSION: Int = 1
}
