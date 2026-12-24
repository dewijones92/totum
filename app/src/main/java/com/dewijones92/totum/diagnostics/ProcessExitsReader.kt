package com.dewijones92.totum.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.core.content.getSystemService
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.diagnostics.ExitReport
import com.dewijones92.totum.data.diagnostics.ExitTraces
import com.dewijones92.totum.data.diagnostics.ProcessExit
import com.dewijones92.totum.data.diagnostics.ProcessExits
import java.io.File

internal fun readProcessExits(context: Context, exits: ProcessExits, report: (ExitReport) -> File?) {
    val manager = context.getSystemService<ActivityManager>()
        ?: return exits.notRead("this device gave no ActivityManager")
    val records = runCatching { manager.getHistoricalProcessExitReasons(context.packageName, 0, 0) }
        .getOrElse { return exits.notRead("Android refused to list them: $it") }
    Diag.log(ProcessExits.TAG, "dewidebug reading why earlier processes ended; memory now: ${memoryNow(context)}")
    val byExit = records.associateBy { it.toExit() }
    exits.handle(
        held = byExit.keys.toList(),
        readTrace = { exit -> byExit[exit]?.traceInputStream?.let { ExitTraces.readBounded(it) } },
        report = { exitReport -> report(exitReport)?.name },
    )
}

private fun ApplicationExitInfo.toExit() = ProcessExit(
    reason = reason,
    description = description,
    status = status,
    importance = importance,
    pssKb = pss,
    rssKb = rss,
    timestampMs = timestamp,
    processName = processName,
    pid = pid,
)
