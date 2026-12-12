package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.inbox.InboxAck
import com.dewijones92.totum.data.inbox.InboxAnswer
import com.dewijones92.totum.data.inbox.InboxMessage
import com.dewijones92.totum.data.inbox.InboxPhone
import com.dewijones92.totum.data.inbox.InboxSend
import com.dewijones92.totum.data.inbox.PhoneInboxRules
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
internal data class HeldMessage(val to: String, val message: InboxMessage)

@Serializable
internal data class InboxFile(val phones: List<InboxPhone> = emptyList(), val held: List<HeldMessage> = emptyList())

internal class PhoneInboxStore(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private var state: InboxFile = load()

    @Synchronized
    fun poll(me: String, label: String): InboxAnswer {
        val now = clock()
        expire(now)
        val others = state.phones.filter { it.id != me }
        state = state.copy(phones = others + InboxPhone(me, label.ifBlank { me }, now))
        save()
        val mine = state.held.filter { it.to == me }.map { it.message }
        Diag.log(
            TAG,
            "poll by $label ($me): ${mine.size} message(s) waiting, ${state.phones.size} phone(s) known, " +
                "${state.held.size} held in all",
        )
        return InboxAnswer(mine, state.phones)
    }

    @Synchronized
    fun send(send: InboxSend): Result {
        val now = clock()
        expire(now)
        if (send.to == send.fromId) return refuse("a phone cannot send to itself", send)
        if (send.items.isEmpty()) return refuse("nothing to send", send)
        if (send.items.size > PhoneInboxRules.MAX_ITEMS_PER_SEND) return refuse("too many items in one send", send)
        if (state.phones.none { it.id == send.to }) return refuse("that phone has never signed in to this Pi", send)
        if (state.held.any { it.to == send.to && it.message.sendId == send.sendId }) {
            Diag.log(TAG, "send ${send.sendId} to ${send.to} was already held, a resend is ignored")
            return Result.Held
        }
        val message = InboxMessage(send.sendId, send.fromId, send.fromLabel, send.sentAtMs, send.items)
        val toThisPhone = state.held.filter { it.to == send.to }
        val dropped = (toThisPhone.size + 1 - PhoneInboxRules.MAX_MESSAGES_PER_PHONE).coerceAtLeast(0)
        val oldest = toThisPhone.take(dropped).toSet()
        state = state.copy(held = state.held.filterNot { it in oldest } + HeldMessage(send.to, message))
        save()
        val capNote = if (dropped > 0) {
            "; dropped the $dropped oldest because the phone's cap is ${PhoneInboxRules.MAX_MESSAGES_PER_PHONE}"
        } else {
            ""
        }
        Diag.log(
            TAG,
            "send ${send.sendId}: ${send.items.size} item(s) from ${send.fromLabel} held for ${send.to}$capNote"
        )
        return Result.Held
    }

    @Synchronized
    fun ack(ack: InboxAck): Int {
        val before = state.held.size
        state = state.copy(held = state.held.filterNot { it.to == ack.me && it.message.sendId in ack.ids })
        val removed = before - state.held.size
        if (removed > 0) save()
        Diag.log(
            TAG,
            "ack by ${ack.me}: ${ack.ids.size} id(s) named, $removed message(s) removed, ${state.held.size} held",
        )
        return removed
    }

    private fun refuse(why: String, send: InboxSend): Result {
        Diag.warn(TAG, "send ${send.sendId} from ${send.fromId} to ${send.to} refused: $why")
        return Result.Refused(why)
    }

    private fun expire(now: Long) {
        val keep = state.held.filter { now - it.message.sentAtMs <= PhoneInboxRules.KEEP_MS }
        if (keep.size != state.held.size) {
            val dropped = state.held.size - keep.size
            Diag.log(TAG, "$dropped message(s) older than ${PhoneInboxRules.KEEP_DAYS} days dropped")
            state = state.copy(held = keep)
        }
    }

    private fun load(): InboxFile = runCatching {
        if (file.exists()) AskJson.decodeFromString(InboxFile.serializer(), file.readText()) else InboxFile()
    }.getOrElse {
        Diag.warn(TAG, "the phone inbox file could not be read, starting empty: $it")
        InboxFile()
    }

    private fun save() {
        file.parentFile?.mkdirs()
        file.writeTextReplacing(AskJson.encodeToString(InboxFile.serializer(), state))
    }

    sealed interface Result {
        data object Held : Result

        data class Refused(val why: String) : Result
    }

    private companion object {
        const val TAG = "inbox"
    }
}

internal class PhoneInboxRoutes(private val store: PhoneInboxStore) : Routes {
    override fun handles(path: String): Boolean = path == INBOX || path == SEND || path == ACK

    override fun handle(exchange: HttpExchange, method: String, path: String) {
        when {
            method == "GET" && path == INBOX -> poll(exchange)
            method == "POST" && path == SEND -> send(exchange)
            method == "POST" && path == ACK -> ack(exchange)
            else -> exchange.reply(NOT_FOUND, """{"error":"no such route: $method $path"}""")
        }
    }

    private fun poll(exchange: HttpExchange) {
        val me = exchange.query("me")?.takeIf { it.isNotBlank() }
            ?: return exchange.reply(BAD_REQUEST, """{"error":"me is required"}""")
        val answer = store.poll(me, exchange.query("label").orEmpty())
        exchange.reply(OK, AskJson.encodeToString(InboxAnswer.serializer(), answer))
    }

    private fun send(exchange: HttpExchange) {
        val send = runCatching {
            AskJson.decodeFromString(InboxSend.serializer(), exchange.requestBody.bufferedReader().readText())
        }.getOrNull() ?: return exchange.reply(BAD_REQUEST, """{"error":"unreadable send"}""")
        when (val result = store.send(send)) {
            PhoneInboxStore.Result.Held -> exchange.reply(OK, """{"ok":true}""")
            is PhoneInboxStore.Result.Refused ->
                exchange.reply(BAD_REQUEST, AskJson.encodeToString(ErrorBody.serializer(), ErrorBody(result.why)))
        }
    }

    private fun ack(exchange: HttpExchange) {
        val ack = runCatching {
            AskJson.decodeFromString(InboxAck.serializer(), exchange.requestBody.bufferedReader().readText())
        }.getOrNull() ?: return exchange.reply(BAD_REQUEST, """{"error":"unreadable ack"}""")
        store.ack(ack)
        exchange.reply(OK, """{"ok":true}""")
    }

    @Serializable
    private data class ErrorBody(val error: String)

    private companion object {
        const val INBOX = "/inbox"
        const val SEND = "/inbox/send"
        const val ACK = "/inbox/ack"
        const val OK = 200
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
    }
}
