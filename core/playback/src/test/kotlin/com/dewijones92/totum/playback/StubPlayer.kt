package com.dewijones92.totum.playback

import androidx.media3.common.Player
import java.lang.reflect.Proxy

internal fun stubPlayer(answer: (method: String, args: List<Any?>) -> Any?): Player =
    Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
        val given = answer(method.name, args?.toList().orEmpty())
        if (given !== Unanswered) {
            given
        } else {
            when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Long.TYPE -> 0L
                java.lang.Integer.TYPE -> 0
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as Player

internal object Unanswered
