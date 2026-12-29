package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.LifecycleStartEffect
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.reminders.kit.HoldScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

internal class Company(private val endsInMs: () -> Long? = { null }) {
    var here by mutableStateOf(true)
    var touches by mutableIntStateOf(0)
    var held by mutableStateOf(false)
    var there by mutableStateOf(true)
    val stays: Boolean get() = endsInMs().let { it == null || it > 0 }

    suspend fun isBack() {
        if (!there) snapshotFlow { there }.first { it }
    }
}

@Composable
internal fun rememberCompany(endsInMs: () -> Long?): Company {
    val company = remember { Company(endsInMs) }
    LifecycleStartEffect(company) {
        company.there = true
        onStopOrDispose { company.there = false }
    }
    LaunchedEffect(company.touches) {
        company.here = true
        delay(RESTS_AFTER_MS)
        company.here = false
    }
    HoldScreen(
        keepOn = company.here,
        tag = KidsCorner.TAG,
        entered = "keepScreenOn=${company.here}: " +
            if (company.here) "somebody is here" else "no touch for ${RESTS_AFTER_MS}ms, so the scene rests",
    )
    return company
}

internal fun Modifier.noticing(
    company: Company,
    finger: (Offset?) -> Unit = {},
    pressed: () -> Unit = {},
): Modifier = pointerInput(company) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press) {
                company.touches++
                pressed()
            }
            company.held = event.changes.any { it.pressed }
            finger(event.changes.firstOrNull { it.pressed }?.position)
        }
    }
}

internal const val RESTS_AFTER_MS = 120_000L
