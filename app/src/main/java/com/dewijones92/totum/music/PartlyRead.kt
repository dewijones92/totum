package com.dewijones92.totum.music

import com.dewijones92.totum.innertube.music.LibraryResult

internal fun <T> LibraryResult<List<T>>.onto(held: List<T>, keyOf: (T) -> String): List<T> {
    val read = this as? LibraryResult.Success ?: return emptyList()
    if (read.complete) return read.value
    val listed = read.value.mapTo(HashSet(), keyOf)
    return read.value + held.filterNot { keyOf(it) in listed }
}

internal fun <T> LibraryResult.Success<List<T>>.lists(wanted: (T) -> Boolean): Boolean? = when {
    value.any(wanted) -> true
    complete -> false
    else -> null
}

internal val LibraryResult<*>.partlyRead: Boolean get() = this is LibraryResult.Success && !complete
