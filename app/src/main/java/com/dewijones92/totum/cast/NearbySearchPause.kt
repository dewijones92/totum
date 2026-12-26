package com.dewijones92.totum.cast

import com.dewijones92.totum.common.LogOnChange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest

/** Under the kid lock nobody can see the list of speakers, so nothing looks for them unless something is casting. */
internal fun nearbySearchWanted(
    kidLocked: Flow<Boolean>,
    castingTo: Flow<String?>,
    nearbyPlayingOn: Flow<String?>,
    changes: LogOnChange = searches,
): Flow<Boolean> = combine(kidLocked, castingTo, nearbyPlayingOn) { locked, cast, nearby ->
    val casting = cast != null || nearby != null
    val wanted = !locked || casting
    changes.log(
        "wanted",
        "dewidebug nearby search ${if (wanted) "may run" else "is paused"} [kidLocked=$locked casting=$casting]",
    )
    wanted
}.distinctUntilChanged()

/** Collects this flow only while [wanted] is true. While it is not, nothing new is said and the last value stands. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> Flow<T>.pausedUnless(wanted: Flow<Boolean>): Flow<T> =
    wanted.distinctUntilChanged().flatMapLatest { on -> if (on) this@pausedUnless else emptyFlow() }

private val searches = LogOnChange("cast-discovery")
