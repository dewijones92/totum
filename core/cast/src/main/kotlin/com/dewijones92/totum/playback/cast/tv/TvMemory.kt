package com.dewijones92.totum.playback.cast.tv

public class PairedPhone(public val id: String, public val name: String, public val secret: String) {
    override fun toString(): String = "PairedPhone($id, $name)"
}

public interface TvMemory {
    public fun phones(): List<PairedPhone>

    public fun keep(phone: PairedPhone)

    public fun forgetAll()
}
