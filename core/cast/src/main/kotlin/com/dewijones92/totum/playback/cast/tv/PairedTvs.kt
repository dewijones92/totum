package com.dewijones92.totum.playback.cast.tv

import java.util.concurrent.ConcurrentHashMap

public data class RememberedTv(val id: String, val name: String, val host: String, val port: Int)

public interface PairedTvs {
    public val phoneId: String

    public val phoneName: String

    public fun secretFor(tvId: String): String?

    public fun keep(tvId: String, secret: String)

    public fun forget(tvId: String)

    public fun remembered(): List<RememberedTv>

    public fun remember(tv: RememberedTv)
}

public class PairedTvsInMemory(
    override val phoneId: String,
    override val phoneName: String,
) : PairedTvs {
    private val secrets = ConcurrentHashMap<String, String>()
    private val places = ConcurrentHashMap<String, RememberedTv>()

    override fun secretFor(tvId: String): String? = secrets[tvId]

    override fun keep(tvId: String, secret: String) {
        secrets[tvId] = secret
    }

    override fun forget(tvId: String) {
        secrets.remove(tvId)
        places.remove(tvId)
    }

    override fun remembered(): List<RememberedTv> = places.values.toList()

    override fun remember(tv: RememberedTv) {
        if (secrets.containsKey(tv.id)) places[tv.id] = tv
    }
}
