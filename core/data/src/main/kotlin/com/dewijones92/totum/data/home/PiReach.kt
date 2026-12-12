package com.dewijones92.totum.data.home

public enum class PiReach {
    REACHED,
    TOO_OLD,
    NO_ANSWER,
    NOT_SET_UP,
    ;

    public companion object {
        public fun of(answer: HomeAnswer<*>): PiReach = when (answer) {
            is HomeAnswer.Ok -> REACHED
            is HomeAnswer.No -> if (answer.piTooOld) TOO_OLD else NO_ANSWER
        }
    }
}
