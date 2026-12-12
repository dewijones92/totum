package com.dewijones92.totum.inbox

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.inbox.InboxPhone
import com.dewijones92.totum.data.inbox.NewFromPhones
import com.dewijones92.totum.data.inbox.PhoneInboxRules
import com.dewijones92.totum.data.inbox.PhoneInboxSync
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.downloads.home.Started
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.UUID

class PhoneInboxHub(
    val received: NewFromPhones,
    val sync: PhoneInboxSync,
    private val home: () -> HomeDownloads,
    private val me: () -> Requester,
    private val operations: Operations,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    class Ask(val title: String, val items: List<PlayableItem>)

    private val asking = MutableSharedFlow<Ask>(extraBufferCapacity = ASKS_HELD)
    val asks: SharedFlow<Ask> = asking.asSharedFlow()

    fun ask(title: String, items: List<PlayableItem>) {
        if (items.isEmpty()) {
            Diag.log(TAG, "send to another phone: asked with nothing selected, no picker shown")
            return
        }
        Diag.log(TAG, "send to another phone: picker asked for \"$title\" (${items.size} item(s))")
        asking.tryEmit(Ask(title, items))
    }

    suspend fun send(ask: Ask, to: InboxPhone, label: (String) -> String, said: SendWords): OperationEnd {
        val requester = me()
        val message = PhoneInboxRules.send(requester, to, ask.items.map { it.toBackup() }, newId(), clock())
        Diag.log(
            TAG,
            "send to another phone: ${message.items.size} of ${ask.items.size} item(s) to ${to.label} " +
                "[sendId=${message.sendId} from=${requester.label}]",
        )
        return operations.tracking("phone-send:${message.sendId}", OperationKind.TASK, label(to.label)) {
            when (val started = home().sendToPhone(message, ask.title, to.label)) {
                is Started.Accepted -> OperationEnd.Done(message.items.size, note = said.done(to.label))
                is Started.Held -> OperationEnd.Done(message.items.size, note = said.held(to.label))
                is Started.Refused -> OperationEnd.Failed(said.refused(to.label, started.reason))
                Started.NoHomeServer -> OperationEnd.Failed(said.refused(to.label, "no home server"))
            }
        }
    }

    class SendWords(
        val done: (String) -> String,
        val held: (String) -> String,
        val refused: (String, String) -> String,
    )

    private companion object {
        const val TAG = "inbox"
        const val ASKS_HELD = 4
    }
}
