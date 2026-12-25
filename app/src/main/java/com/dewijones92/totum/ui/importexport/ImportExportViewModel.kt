package com.dewijones92.totum.ui.importexport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.BackupCodec
import com.dewijones92.totum.data.backup.BackupReadResult
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.importexport.ImportOutcome
import com.dewijones92.totum.importexport.ImportSummary
import com.dewijones92.totum.importexport.SubscriptionImporter
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.queue.QueueRestored
import com.dewijones92.totum.subscriptions.SubscriptionsExport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drives the Import / Export screen: runs an import off the main thread and
 * exposes its progress/result, and builds the OPML export on demand. File IO
 * (reading the picked file, writing the export) stays in the composable, which
 * owns the `Context`; this holds no Android types.
 */
class ImportExportViewModel(
    private val backup: BackupService,
    private val messages: Messages,
    private val importer: SubscriptionImporter,
    val signedIn: StateFlow<Boolean>,
    private val operations: Operations,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    sealed interface State {
        data object Idle : State
        data class Imported(val summary: ImportSummary, val stopped: Boolean = false) : State
        data class Failed(val detail: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    fun import(content: String) {
        if (busy(IMPORT_KEY)) return Diag.log("subs", "an import is already running; the second file was not read")
        // Default dispatcher: parsing (DOM/JSON over a whole export file) is CPU work
        // that must not block the main thread; downstream network calls switch to IO themselves.
        viewModelScope.launch(work) {
            var soFar = ImportSummary()
            try {
                val end = operations.tracking(IMPORT_KEY, OperationKind.TASK, messages.importing) { progress ->
                    val outcome = importer.import(content) { done, total, summary ->
                        soFar = summary
                        progress?.report(step = done, steps = total)
                        progress?.detail(messages.importedOf(done, total))
                    }
                    ended(outcome)
                }
                if (end is OperationEnd.Failed) _state.value = State.Failed(end.why)
            } catch (cancelled: CancellationException) {
                Diag.log("subs", "import stopped part-way: $soFar")
                _state.value = State.Imported(soFar, stopped = true)
                throw cancelled
            }
        }
    }

    private fun ended(outcome: ImportOutcome): OperationEnd = when (outcome) {
        is ImportOutcome.Done -> {
            Diag.log("subs", "import finished: ${outcome.summary}")
            _state.value = State.Imported(outcome.summary)
            OperationEnd.Done(outcome.summary.podcastsAdded + outcome.summary.channelsAdded)
        }
        is ImportOutcome.ParseError -> {
            _state.value = State.Failed(outcome.detail)
            OperationEnd.Nothing
        }
    }

    sealed interface OpmlExport {
        data class Built(val text: String) : OpmlExport
        data class Refused(val why: String) : OpmlExport
    }

    suspend fun buildOpml(): OpmlExport =
        try {
            OpmlExport.Built(importer.exportOpml())
        } catch (refused: SubscriptionsExport.ExportException) {
            Diag.warn("subs", "dewidebug OPML export refused", refused)
            OpmlExport.Refused(refused.message.orEmpty())
        }

    suspend fun buildBackup(): String {
        val made = backup.create()
        return withContext(Dispatchers.Default) { BackupCodec.encode(made) }
    }

    fun busy(key: String): Boolean = operations.isRunning(key)

    /** Runs [block] on the progress strip. An error in it is told in the words of [failed], never thrown. */
    suspend fun told(key: String, label: String, failed: (String) -> String, block: suspend () -> Told): Told {
        var said: Told? = null
        val end = operations.tracking(key, OperationKind.TASK, label) {
            val told = block()
            said = told
            if (told.worked) OperationEnd.Done(1) else OperationEnd.Failed(told.message)
        }
        return said ?: Told(failed((end as? OperationEnd.Failed)?.why.orEmpty()), worked = false)
    }

    class Told(val message: String, val queue: QueueRestored.Now? = null, val worked: Boolean = true)

    fun couldNotRead() {
        _state.value = State.Failed(messages.unreadable)
    }

    /**
     * Applies a backup file and returns what to tell the user. A message rather than a
     * state because there is nothing to keep afterwards — the result is the library
     * itself, which every screen is already observing.
     */
    suspend fun restore(content: String): Told =
        when (val read = withContext(Dispatchers.Default) { BackupCodec.decode(content) }) {
            is BackupReadResult.Unreadable -> Told(messages.unreadable, worked = false)
            is BackupReadResult.TooNew -> Told(messages.tooNew, worked = false)
            is BackupReadResult.Ok -> backup.restore(read.backup).let {
                Told(messages.restored(it), it.queue as? QueueRestored.Now)
            }
        }

    /** Strings supplied by the screen, so this stays free of Android resources. */
    class Messages(
        val unreadable: String,
        val tooNew: String,
        val restored: (BackupService.RestoreSummary) -> String,
        val importing: String,
        val importedOf: (Int, Int) -> String,
    )

    fun clearResult() {
        _state.value = State.Idle
    }

    companion object {
        private const val IMPORT_KEY = "import-subscriptions"

        /** [messages] comes from the screen, which owns the string resources. */
        fun factory(container: AppContainer, messages: Messages): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ImportExportViewModel(
                    backup = container.backupService,
                    messages = messages,
                    importer = container.subscriptionImporter,
                    signedIn = container.accountSubscriptions.signedIn,
                    operations = container.operations,
                )
            }
        }
    }
}
