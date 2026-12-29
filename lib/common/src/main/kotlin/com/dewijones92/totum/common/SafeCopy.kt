package com.dewijones92.totum.common

/**
 * A copy of a concurrent collection that another thread may be emptying. Kotlin's `toList()` and `toSet()` ask for the
 * size first, and throw when it was one and that one is gone by the time they take it.
 */
public fun <T> Collection<T>.safeCopy(): List<T> = ArrayList(this)
