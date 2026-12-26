package com.dewijones92.totum.data.inbox

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.home.PiReach
import com.dewijones92.totum.data.targets.Requester
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder

@Serializable
public data class InboxPhone(val id: String, val label: String, val lastSeenMs: Long)

@Serializable
public data class InboxMessage(
    val sendId: String,
    val fromId: String,
    val fromLabel: String,
    val sentAtMs: Long,
    val items: List<BackupItem>,
)

@Serializable
public data class InboxAnswer(
    val messages: List<InboxMessage> = emptyList(),
    val phones: List<InboxPhone> = emptyList()
)

@Serializable
public data class InboxSend(
    val sendId: String,
    val fromId: String,
    val fromLabel: String,
    val to: String,
    val sentAtMs: Long,
    val items: List<BackupItem>,
)

@Serializable
public data class InboxAck(val me: String, val ids: List<String>)

public object PhoneInboxRules {
    public const val MAX_ITEMS_PER_SEND: Int = 100
    public const val MAX_MESSAGES_PER_PHONE: Int = 200
    public const val KEEP_DAYS: Long = 30
    public const val KEEP_MS: Long = KEEP_DAYS * 24 * 60 * 60 * 1000
    public const val MAX_NEW_KEPT: Int = 500

    public fun send(me: Requester, to: InboxPhone, items: List<BackupItem>, sendId: String, now: Long): InboxSend =
        InboxSend(sendId, me.id, me.label, to.id, now, items.take(MAX_ITEMS_PER_SEND))
}

public interface PhoneInboxApi {
    public suspend fun poll(me: Requester): HomeAnswer<InboxAnswer>

    public suspend fun send(send: InboxSend): HomeAnswer<Unit>

    public suspend fun ack(me: Requester, ids: List<String>): HomeAnswer<Unit>
}

public class PhoneInboxClient(client: OkHttpClient, private val base: String, token: () -> String) : PhoneInboxApi {
    private val pi = HomePiCall(client, token, "inbox")
    private val json = "application/json".toMediaType()

    override suspend fun poll(me: Requester): HomeAnswer<InboxAnswer> {
        val query = "me=${enc(me.id)}&label=${enc(me.label)}"
        return pi.call("GET /inbox", { Request.Builder().url("$base/inbox?$query").get() }, InboxAnswer.serializer())
    }

    override suspend fun send(send: InboxSend): HomeAnswer<Unit> {
        val body = AskJson.encodeToString(InboxSend.serializer(), send).toRequestBody(json)
        return pi.call("POST /inbox/send ${send.sendId}", { Request.Builder().url("$base/inbox/send").post(body) }) { }
    }

    override suspend fun ack(me: Requester, ids: List<String>): HomeAnswer<Unit> {
        val body = AskJson.encodeToString(InboxAck.serializer(), InboxAck(me.id, ids)).toRequestBody(json)
        return pi.call("POST /inbox/ack", { Request.Builder().url("$base/inbox/ack").post(body) }) { }
    }

    private fun enc(text: String) = URLEncoder.encode(text, Charsets.UTF_8)
}

@Serializable
public data class NewFromPhone(
    val key: String,
    val sendId: String,
    val fromLabel: String,
    val sentAtMs: Long,
    val receivedAtMs: Long,
    val item: BackupItem,
)

public interface NewFromPhonesStore {
    public fun load(): List<NewFromPhone>

    public fun save(entries: List<NewFromPhone>)
}

public class InMemoryNewFromPhones(private var held: List<NewFromPhone> = emptyList()) : NewFromPhonesStore {
    override fun load(): List<NewFromPhone> = held

    override fun save(entries: List<NewFromPhone>) {
        held = entries
    }
}

public class FileNewFromPhones(private val file: File) : NewFromPhonesStore {
    private val serializer = ListSerializer(NewFromPhone.serializer())

    override fun load(): List<NewFromPhone> = runCatching {
        if (file.exists()) AskJson.decodeFromString(serializer, file.readText()) else emptyList()
    }.getOrElse {
        Diag.warn("inbox", "the New inbox could not be read, starting empty: $it")
        emptyList()
    }

    override fun save(entries: List<NewFromPhone>) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeTextReplacing(AskJson.encodeToString(serializer, entries))
        }.onFailure { Diag.warn("inbox", "the New inbox could not be saved: $it") }
    }
}

public class NewFromPhones(
    private val store: NewFromPhonesStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val held = MutableStateFlow(store.load().distinctBy { it.key })
    public val entries: StateFlow<List<NewFromPhone>> = held.asStateFlow()

    public fun add(message: InboxMessage): Int {
        val known = held.value.mapTo(mutableSetOf()) { it.key }
        val fresh = message.items.map { item ->
            val key = "${message.sendId}|${item.itemId}"
            NewFromPhone(key, message.sendId, message.fromLabel, message.sentAtMs, clock(), item)
        }.filter { it.key !in known }.distinctBy { it.key }
        if (fresh.isEmpty()) {
            Diag.log("inbox", "send ${message.sendId} from ${message.fromLabel}: nothing new, already held")
            return 0
        }
        held.update { (it + fresh).takeLast(PhoneInboxRules.MAX_NEW_KEPT) }
        store.save(held.value)
        Diag.log(
            "inbox",
            "send ${message.sendId} from ${message.fromLabel}: ${fresh.size} new, ${held.value.size} held"
        )
        return fresh.size
    }

    public fun dismiss(key: String, why: String) {
        if (held.value.none { it.key == key }) return
        held.update { list -> list.filterNot { it.key == key } }
        store.save(held.value)
        Diag.log("inbox", "dismissed $key ($why); ${held.value.size} left")
    }

    public fun dismissAll(why: String) {
        val count = held.value.size
        held.value = emptyList()
        store.save(emptyList())
        Diag.log("inbox", "dismissed all $count ($why)")
    }
}

public data class InboxPoll(val newItems: Int, val fromLabels: List<String>, val note: String, val reach: PiReach) {
    val reached: Boolean get() = reach == PiReach.REACHED
}

public class PhoneInboxSync(
    private val api: () -> PhoneInboxApi?,
    private val me: () -> Requester,
    private val received: NewFromPhones,
    private val announce: (items: Int, from: List<String>) -> Unit = { _, _ -> },
) {
    private val seen = MutableStateFlow<List<InboxPhone>>(emptyList())
    public val phones: StateFlow<List<InboxPhone>> = seen.asStateFlow()
    private val lastReach = MutableStateFlow<PiReach?>(null)
    public val reach: StateFlow<PiReach?> = lastReach.asStateFlow()

    public suspend fun poll(why: String): InboxPoll {
        val polled = pollNow(why)
        lastReach.value = polled.reach
        return polled
    }

    private suspend fun pollNow(why: String): InboxPoll {
        val home = api() ?: return skipped("no home server is set up", PiReach.NOT_SET_UP)
        val requester = me()
        return when (val answer = home.poll(requester)) {
            is HomeAnswer.No -> {
                val reach = PiReach.of(answer)
                val said = when (reach) {
                    PiReach.TOO_OLD -> "the Pi needs updating, it does not know /inbox"
                    else -> "the Pi did not answer"
                }
                skipped("$said ($why): ${answer.reason}", reach)
            }
            is HomeAnswer.Ok -> take(home, requester, answer.value, why)
        }
    }

    private suspend fun take(home: PhoneInboxApi, requester: Requester, answer: InboxAnswer, why: String): InboxPoll {
        seen.value = answer.phones.filter { it.id != requester.id }
        val added = answer.messages.map { it to received.add(it) }
        if (answer.messages.isNotEmpty()) {
            val acked = home.ack(requester, answer.messages.map { it.sendId })
            if (acked is HomeAnswer.No) Diag.warn("inbox", "the Pi was not told these arrived: ${acked.reason}")
        }
        val newItems = added.sumOf { it.second }
        val labels = added.filter { it.second > 0 }.map { it.first.fromLabel }.distinct()
        if (newItems > 0) announce(newItems, labels)
        val note = "polled ($why): ${answer.messages.size} message(s), $newItems new item(s), " +
            "${seen.value.size} other phone(s) known"
        Diag.log("inbox", note)
        return InboxPoll(newItems, labels, note, PiReach.REACHED)
    }

    private fun skipped(why: String, reach: PiReach): InboxPoll {
        Diag.log("inbox", "not polled: $why [reach=$reach]")
        return InboxPoll(0, emptyList(), why, reach)
    }
}
