package com.dewijones92.totum.data.phone.google

public interface PickMarker {
    public fun begin(phase: String, atMs: Long)

    public fun phase(phase: String)

    public fun end()

    public fun takeLeftBehind(): LeftBehind?

    public data class LeftBehind(val phase: String, val startedAtMs: Long)

    public companion object {
        public val NONE: PickMarker = object : PickMarker {
            override fun begin(phase: String, atMs: Long) = Unit

            override fun phase(phase: String) = Unit

            override fun end() = Unit

            override fun takeLeftBehind(): LeftBehind? = null
        }
    }
}
