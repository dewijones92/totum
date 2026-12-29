package com.dewijones92.totum.clock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.library.LibraryClock

@Composable
internal fun libraryClock(clock: ClockController): LibraryClock {
    val context = LocalContext.current
    val resources = LocalResources.current
    val memory by clock.view.collectAsStateWithLifecycle()
    val now = clock.now()
    val detail = memory.soonest(now)?.let {
        val at = context.atTime(now.wallMs + it.leftMs(now))
        stringResource(R.string.clock_tile_next, resources.title(it.face, it.lengthMs), at)
    }
    return LibraryClock(detail) {
        Diag.log(ClockController.TAG, "dewidebug clock tile of the Library opened the clock")
        context.startActivity(ClockActivity.intent(context))
    }
}
