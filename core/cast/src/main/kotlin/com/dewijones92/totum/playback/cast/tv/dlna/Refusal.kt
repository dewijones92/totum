package com.dewijones92.totum.playback.cast.tv.dlna

internal enum class Refusal(val code: Int, val words: String) {
    INVALID_ACTION(401, "Invalid Action"),
    INVALID_ARGS(402, "Invalid Args"),
    NOT_AUTHORIZED(606, "Action not authorized"),
    NO_TRANSITION(701, "Transition not available"),
    LOCKED(705, "Transport is locked"),
    NO_CONNECTION(706, "Invalid connection reference"),
    SEEK_MODE(710, "Seek mode not supported"),
    SEEK_TARGET(711, "Illegal seek target"),
    TYPE(714, "Illegal MIME-type"),
    ADDRESS(716, "Resource not found"),
    SPEED(717, "Play speed not supported"),
    INSTANCE(718, "Invalid InstanceID"),
}
