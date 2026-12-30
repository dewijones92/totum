package com.dewijones92.totum.parts

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.library.LibraryPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object PartRequests {
    private val pending = MutableStateFlow<LibraryPage?>(null)
    val requested: StateFlow<LibraryPage?> = pending.asStateFlow()

    private var visiting: TotumPart? = null

    fun open(page: LibraryPage) {
        pending.value = page
    }

    fun consumed() {
        pending.value = null
    }

    fun visit(part: TotumPart, way: PartWay) {
        visiting = part.takeIf { way.leavesOnBack }
    }

    fun movedOn(why: String) {
        visiting?.let { Diag.log(PartDoors.TAG, "dewidebug ${it.key}: back stays inside Totum from now on, $why") }
        visiting = null
    }

    fun arrivedAtTheFrontDoor(intent: Intent) {
        if (intent.action != Intent.ACTION_MAIN || !intent.hasCategory(Intent.CATEGORY_LAUNCHER)) return
        movedOn("Totum was opened from its own icon")
    }

    fun leave(part: TotumPart?, activity: Activity?): Boolean {
        if (part == null || activity == null || part != visiting) return false
        visiting = null
        activity.stepAside("back from ${part.key} leaves Totum, as it came")
        return true
    }
}

internal fun Activity.stepAside(why: String) {
    val alone = isTaskRoot
    Diag.log(PartDoors.TAG, "dewidebug $why (own task=$alone)")
    if (alone) moveTaskToBack(true) else finish()
}

@Composable
internal fun AnswerPartRequests(consume: Boolean, open: (LibraryPage) -> Unit) {
    val asked by PartRequests.requested.collectAsState()
    LaunchedEffect(asked) {
        val page = asked ?: return@LaunchedEffect
        open(page)
        if (consume) PartRequests.consumed()
    }
}

/** Back out of [part]: out of Totum when it was opened from outside, otherwise [close]. */
@Composable
internal fun rememberWayOut(part: TotumPart?, close: () -> Unit): () -> Unit {
    val activity = LocalActivity.current
    var left by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (left) {
            left = false
            close()
        }
    }
    return { if (PartRequests.leave(part, activity)) left = true else close() }
}
