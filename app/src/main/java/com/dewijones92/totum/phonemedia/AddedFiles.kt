package com.dewijones92.totum.phonemedia

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.phone.Added
import com.dewijones92.totum.data.phone.PickedFiles
import com.dewijones92.totum.data.phone.SharedFileOffer
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlaylistLanding(val name: String, val add: suspend (List<PlayableItem>) -> Unit)

data class AddedResult(val results: List<Added>, val intoPlaylist: String? = null) {
    val items: List<Added.Item> get() = results.filterIsInstance<Added.Item>()
}

class AddedFiles(
    private val picked: PickedFiles,
    private val describer: PickedFileDescribing,
    private val operations: Operations,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val result = MutableStateFlow<AddedResult?>(null)
    val latest: StateFlow<AddedResult?> = result.asStateFlow()

    fun add(offers: List<SharedFileOffer>, via: String, subject: String, into: PlaylistLanding? = null) {
        if (offers.isEmpty()) {
            Diag.log("phone-media", "nothing was chosen to add via $via; no sheet shown")
            return
        }
        scope.launch {
            operations.track(KEY, OperationKind.TASK, subject) { progress ->
                val files = withContext(io) { offers.map(describer::describe) }
                val added = picked.add(files, via)
                val kept = added.filterIsInstance<Added.Item>()
                progress.report(found = kept.size)
                if (into != null && kept.isNotEmpty()) {
                    into.add(kept.map { it.playable })
                    Diag.log("phone-media", "put ${kept.size} added file(s) straight into playlist \"${into.name}\"")
                }
                result.value = AddedResult(added, into?.name?.takeIf { kept.isNotEmpty() })
                if (kept.isEmpty()) {
                    OperationEnd.NothingBecause("${added.size} file(s) could not be added")
                } else {
                    OperationEnd.Done(kept.size, partial = kept.size < added.size)
                }
            }
        }
    }

    fun dismiss() {
        Diag.log("phone-media", "the added-files sheet was closed (had ${result.value?.results?.size ?: 0} result(s))")
        result.value = null
    }

    private companion object {
        const val KEY = "add-files"
    }
}
