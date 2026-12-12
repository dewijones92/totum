package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.inbox.InboxSend
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
public sealed interface OutboxEntry {
    public val key: String
    public val title: String
    public val queuedAtEpochMs: Long
}

@Serializable
@SerialName("job")
public data class QueuedJob(
    override val key: String,
    override val title: String,
    override val queuedAtEpochMs: Long,
    val request: HomeJobRequest,
) : OutboxEntry

@Serializable
@SerialName("shared")
public data class QueuedShare(
    override val key: String,
    override val title: String,
    override val queuedAtEpochMs: Long,
    val text: String,
) : OutboxEntry

@Serializable
@SerialName("phone-send")
public data class QueuedPhoneSend(
    override val key: String,
    override val title: String,
    override val queuedAtEpochMs: Long,
    val send: InboxSend,
    val toLabel: String,
) : OutboxEntry

@Serializable
internal data class OutboxFile(val entries: List<OutboxEntry>)

public interface OutboxStore {
    public fun load(): List<OutboxEntry>

    public fun save(entries: List<OutboxEntry>)
}

public class InMemoryOutbox(private var held: List<OutboxEntry> = emptyList()) : OutboxStore {
    override fun load(): List<OutboxEntry> = held

    override fun save(entries: List<OutboxEntry>) {
        held = entries
    }
}

public class FileOutbox(private val file: File) : OutboxStore {
    override fun load(): List<OutboxEntry> {
        if (!file.isFile) return emptyList()
        return try {
            AskJson.decodeFromString(OutboxFile.serializer(), file.readText()).entries
        } catch (failure: kotlinx.serialization.SerializationException) {
            unreadable(failure.javaClass.simpleName)
        } catch (failure: java.io.IOException) {
            unreadable(failure.javaClass.simpleName)
        }
    }

    private fun unreadable(why: String): List<OutboxEntry> {
        Diag.warn(TAG, "dewidebug the saved send-home outbox could not be read ($why); starting with it empty")
        file.keepAsideUnreadable(TAG, "send-home outbox")
        return emptyList()
    }

    override fun save(entries: List<OutboxEntry>) {
        file.parentFile?.mkdirs()
        file.writeTextReplacing(AskJson.encodeToString(OutboxFile.serializer(), OutboxFile(entries)), durable = true)
    }

    private companion object {
        const val TAG = "home"
    }
}
