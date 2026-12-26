package com.dewijones92.totum.playback.cast.tv

import java.util.concurrent.ConcurrentHashMap

public interface PairedTvs {
    public val phoneId: String

    public val phoneName: String

    public fun secretFor(tvId: String): String?

    public fun keep(tvId: String, secret: String)

    public fun forget(tvId: String)
}

public class PairedTvsInMemory(
    override val phoneId: String,
    override val phoneName: String,
) : PairedTvs {
    private val secrets = ConcurrentHashMap<String, String>()

    override fun secretFor(tvId: String): String? = secrets[tvId]

    override fun keep(tvId: String, secret: String) {
        secrets[tvId] = secret
    }

    override fun forget(tvId: String) {
        secrets.remove(tvId)
    }
}
