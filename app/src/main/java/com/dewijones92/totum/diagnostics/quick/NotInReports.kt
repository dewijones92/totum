package com.dewijones92.totum.diagnostics.quick

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import java.util.concurrent.atomic.AtomicInteger

internal object NotInReports {
    private val shown = AtomicInteger()
    val onScreen: Boolean get() = shown.get() > 0

    fun appears() {
        shown.incrementAndGet()
    }

    fun goes() {
        shown.decrementAndGet()
    }
}

@Composable
internal fun KeepOutOfReports() = DisposableEffect(Unit) {
    NotInReports.appears()
    onDispose(NotInReports::goes)
}
