package com.dewijones92.totum.pictures

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.network.LinkHealth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

object PictureRetries {
    private val never: Flow<Unit> = MutableSharedFlow()

    @Volatile
    private var back: Flow<Unit> = never

    @Volatile
    private var counted: () -> Unit = {}

    val networkBack: Flow<Unit> get() = back

    fun use(networkBack: Flow<Unit>?, triedAgain: () -> Unit = {}) {
        back = networkBack ?: never
        counted = triedAgain
    }

    internal fun triedAgain() = counted()
}

@Stable
internal class PictureAttempt {
    var number by mutableIntStateOf(0)
        private set
    var waiting by mutableStateOf(false)
        private set

    fun failed(failure: Throwable) {
        waiting = !isGoneForGood(failure)
    }

    fun loaded() {
        waiting = false
    }

    fun again() {
        waiting = false
        number++
        PictureRetries.triedAgain()
    }
}

@Composable
internal fun rememberPictureAttempt(url: HttpUrl): PictureAttempt {
    val attempt = remember(url) { PictureAttempt() }
    if (attempt.waiting) {
        LaunchedEffect(attempt, attempt.number) {
            waitBeforeAnotherTry(attempt.number, PictureRetries.networkBack)
            attempt.again()
        }
    }
    return attempt
}

internal fun Flow<LinkHealth>.improvements(): Flow<Unit> = flow {
    var before: LinkHealth? = null
    collect { after ->
        val was = before
        before = after
        if (was != null && after.betterThan(was)) emit(Unit)
    }
}

private fun LinkHealth.betterThan(was: LinkHealth): Boolean =
    online && (!was.online || (was.weak && !weak) || (was.metered && !metered))

internal suspend fun waitBeforeAnotherTry(triesSoFar: Int, networkBack: Flow<Unit>) {
    val patience = PATIENCE_MS.getOrNull(triesSoFar)
    if (patience == null) {
        networkBack.first()
        delay(SETTLE_LATER_MS)
        return
    }
    val cameBack = withTimeoutOrNull(patience) { networkBack.first() } != null
    if (cameBack) delay(SETTLE_MS)
}

private val PATIENCE_MS = listOf(30_000L, 120_000L, 600_000L)
private const val SETTLE_MS = 1_500L
private const val SETTLE_LATER_MS = 30_000L
