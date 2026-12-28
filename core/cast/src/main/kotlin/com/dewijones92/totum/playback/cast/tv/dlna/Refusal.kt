package com.dewijones92.totum.playback.cast.tv.dlna

internal enum class Refusal(val code: Int, val words: String) {
    INVALID_ACTION(code = 401, words = "Invalid Action"),
    INVALID_ARGS(code = 402, words = "Invalid Args"),
    NOT_AUTHORIZED(code = 606, words = "Action not authorized"),
    NO_TRANSITION(code = 701, words = "Transition not available"),
    LOCKED(code = 705, words = "Transport is locked"),
    NO_CONNECTION(code = 706, words = "Invalid connection reference"),
    SEEK_MODE(code = 710, words = "Seek mode not supported"),
    SEEK_TARGET(code = 711, words = "Illegal seek target"),
    TYPE(code = 714, words = "Illegal MIME-type"),
    ADDRESS(code = 716, words = "Resource not found"),
    SPEED(code = 717, words = "Play speed not supported"),
    INSTANCE(code = 718, words = "Invalid InstanceID"),
}
