package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.ui.report.ReportPlace
import com.dewijones92.totum.ui.report.SendReportRow

@Composable
internal fun ReportOnTop(container: AppContainer) {
    val kidLocked by container.kidLock.locked.collectAsStateWithLifecycle()
    if (!kidLocked) SendReportRow(container, ReportPlace.LIBRARY)
}
