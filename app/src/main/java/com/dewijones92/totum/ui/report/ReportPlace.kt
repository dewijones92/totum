package com.dewijones92.totum.ui.report

import androidx.annotation.StringRes
import com.dewijones92.totum.R

internal enum class ReportPlace(
    val from: String,
    val tag: String,
    @StringRes val title: Int,
    @StringRes val titleForGitHub: Int,
    @StringRes val line: Int,
    @StringRes val noteWhenEmpty: Int,
    val oneLineOnly: Boolean,
) {
    SETTINGS(
        from = "Settings",
        tag = "send-diagnostics-row",
        title = R.string.settings_diagnostics_send,
        titleForGitHub = R.string.report_github_row,
        line = R.string.settings_diagnostics_summary,
        noteWhenEmpty = R.string.settings_diagnostics_note,
        oneLineOnly = false,
    ),
    LIBRARY(
        from = "Library",
        tag = "library-send-report",
        title = R.string.library_report,
        titleForGitHub = R.string.library_report,
        line = R.string.library_report_line,
        noteWhenEmpty = R.string.library_report_note,
        oneLineOnly = true,
    ),
}
