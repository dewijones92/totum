package com.dewijones92.totum.diagnostics

public enum class WaitReason(val logWords: String) {
    NO_NETWORK("the phone has no network"),
    OUT_OF_MEMORY("the phone ran out of memory gathering the state"),
    LOW_MEMORY("the phone is low on memory, and gathering the state waits until it has some to spare"),
    STATE_NOT_GATHERED("the state could not be gathered on the phone"),
    PI_NO_REPLY("your Pi did not answer"),
    PI_ERROR("your Pi answered with an error"),
}
