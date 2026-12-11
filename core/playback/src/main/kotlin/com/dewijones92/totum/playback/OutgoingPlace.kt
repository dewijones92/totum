package com.dewijones92.totum.playback

public object OutgoingPlace {
    public sealed interface Verdict {
        public data class Save(val chosen: Chosen) : Verdict

        public data class Keep(val why: String) : Verdict
    }

    public fun verdict(outgoingId: String?, incomingId: String, ended: Boolean, positionMs: Long): Verdict = when {
        outgoingId.isNullOrBlank() -> Verdict.Keep("the player held no item")
        outgoingId == incomingId -> Verdict.Keep("the same item is starting again, which is not a switch")
        ended -> Verdict.Keep("it ended, and its played mark is the record")
        positionMs <= 0 -> Verdict.Keep("it never got past the start")
        else -> Verdict.Save(Chosen.NO)
    }
}
