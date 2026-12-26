package com.dewijones92.totum.playback.cast.control

public class DeviceTries {
    private var hasPlayed = false
    private var failuresInARow = 0

    public fun newConnection() {
        hasPlayed = false
        failuresInARow = 0
    }

    public fun played() {
        hasPlayed = true
        failuresInARow = 0
    }

    public fun failedAndMayMoveOn(wasToPlay: Boolean = true): Boolean {
        failuresInARow++
        return wasToPlay && hasPlayed && failuresInARow == 1
    }

    override fun toString(): String = "hasPlayed=$hasPlayed failuresInARow=$failuresInARow"
}
