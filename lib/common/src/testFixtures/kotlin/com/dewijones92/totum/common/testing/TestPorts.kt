package com.dewijones92.totum.common.testing

import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

public object TestPorts {
    private const val FIRST = 20_000
    private const val MANY = 12_000

    public const val LAST: Int = FIRST + MANY - 1

    private val next = AtomicInteger(Random.nextInt(MANY))

    public fun free(): Int = generateSequence { FIRST + next.getAndIncrement() % MANY }.take(MANY).first(::isFree)

    private fun isFree(port: Int): Boolean = try {
        ServerSocket(port).use { true }
    } catch (_: IOException) {
        false
    }
}
