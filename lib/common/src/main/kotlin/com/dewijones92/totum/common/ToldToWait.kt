package com.dewijones92.totum.common

public fun toldToWait(said: String): Boolean = WAYS_TO_SAY_IT.any { said.contains(it, ignoreCase = true) }

private val WAYS_TO_SAY_IT = listOf("not a bot", "bot check", "has been rate-limited by YouTube")
