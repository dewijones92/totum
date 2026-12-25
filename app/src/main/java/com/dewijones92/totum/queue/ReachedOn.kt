package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.MediaItemId

data class ReachedOn(
    val itemId: String,
    val device: String,
    val insteadMs: Long? = null,
    val playsOn: SentTo? = null,
)

data class SentTo(val id: String, val label: String)

interface StartOrigins {
    fun starting(id: MediaItemId)
    fun of(id: MediaItemId, atMs: Long): ReachedOn?

    object None : StartOrigins {
        override fun starting(id: MediaItemId) = Unit
        override fun of(id: MediaItemId, atMs: Long): ReachedOn? = null
    }
}
