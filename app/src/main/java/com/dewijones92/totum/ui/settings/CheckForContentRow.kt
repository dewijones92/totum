package com.dewijones92.totum.ui.settings

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.jobs.BackgroundCheck
import com.dewijones92.totum.notifications.NewContentCheck
import com.dewijones92.totum.notifications.asJob
import com.dewijones92.totum.notifications.end
import com.dewijones92.totum.notifications.newContentCheckOf
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.ui.common.rememberWorkThatOutlivesThePage
import kotlinx.coroutines.launch

internal const val CHECK_CONTENT_KEY = "check-content"

/**
 * Runs the six-hourly new-content check by hand, and says what it found.
 *
 * Here because that job was the least observable thing in the app: it runs in the background,
 * every six hours, and until now said nothing at all — so "I never get notified about new
 * episodes" could not be investigated without waiting a quarter of a day per attempt. It calls
 * [NewContentCheck], the SAME object the worker calls, because a button running merely similar
 * code would prove the wrong thing.
 *
 * The undelivered case earns its own message: it almost always means notification permission was
 * never granted, which is a thing the user can simply fix once told.
 */
@Composable
internal fun CheckForContentRow(
    container: AppContainer,
    tell: (Message) -> Unit = container.teller::tell,
) {
    val work = rememberWorkThatOutlivesThePage(container.applicationScope, tell)
    val context = LocalContext.current.applicationContext
    val label = stringResource(R.string.settings_check_content)
    val operations by container.operations.running.collectAsStateWithLifecycle()
    val running = operations.any { it.key == CHECK_CONTENT_KEY }
    var result by remember { mutableStateOf<String?>(null) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !running) {
                result = null
                work.scope.launch {
                    val check = newContentCheckOf(container, context)
                    var said = ""
                    var worked = false
                    container.operations.tracking(CHECK_CONTENT_KEY, OperationKind.TASK, label) {
                        val outcome = check.run()
                        container.lastRuns.note(BackgroundCheck.NEW_CONTENT.job, outcome.asJob())
                        said = context.describe(outcome)
                        worked = outcome.worked
                        outcome.end(said)
                    }
                    result = said
                    work.sayIfThePageIsLeft(said, worked)
                }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(
                    if (running) R.string.settings_check_content_running else R.string.settings_check_content,
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = result ?: stringResource(R.string.settings_check_content_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val NewContentCheck.Outcome.worked: Boolean
    get() = when (this) {
        is NewContentCheck.Outcome.Notified -> failedSources == 0
        is NewContentCheck.Outcome.NothingNew -> failedSources == 0
        is NewContentCheck.Outcome.AlertsOff,
        is NewContentCheck.Outcome.Undelivered,
        is NewContentCheck.Outcome.Failed,
        -> false
    }

/** One phrasing per outcome, so the screen and the log describe the same event. */
private fun Context.describe(outcome: NewContentCheck.Outcome): String = when (outcome) {
    is NewContentCheck.Outcome.NothingNew ->
        if (outcome.failedSources == 0) {
            getString(R.string.settings_check_content_nothing)
        } else {
            unread(outcome.failedSources)
        }
    is NewContentCheck.Outcome.Notified ->
        listOfNotNull(
            resources.getQuantityString(R.plurals.settings_check_content_found, outcome.items, outcome.items),
            outcome.alertsOff.takeIf { it > 0 }?.let(::alertsOff),
            outcome.failedSources.takeIf { it > 0 }?.let(::unread),
        ).joinToString("\n")
    is NewContentCheck.Outcome.AlertsOff ->
        listOfNotNull(
            alertsOff(outcome.items),
            outcome.failedSources.takeIf { it > 0 }?.let(::unread),
        ).joinToString("\n")
    is NewContentCheck.Outcome.Undelivered ->
        resources.getQuantityString(
            R.plurals.settings_check_content_undelivered,
            outcome.items,
            outcome.items,
        )
    is NewContentCheck.Outcome.Failed ->
        getString(R.string.settings_check_content_failed, outcome.error.message ?: outcome.error.javaClass.simpleName)
}

private fun Context.unread(sources: Int): String =
    resources.getQuantityString(R.plurals.settings_check_content_unread, sources, sources)

private fun Context.alertsOff(items: Int): String =
    resources.getQuantityString(R.plurals.settings_check_content_alerts_off, items, items)
