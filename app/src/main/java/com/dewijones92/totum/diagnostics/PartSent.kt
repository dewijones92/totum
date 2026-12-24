package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import java.io.File

internal data class PartSent(val name: String, val have: Long, val total: Long, val atMs: Long) {
    val unfinished: Boolean get() = have < total
    val percent: Int get() = if (total <= 0) 0 else (have * WHOLE / total).toInt()

    private companion object {
        const val WHOLE = 100
    }
}

/**
 * Which uploads are part-sent, and how far. The sink is the one that knows, and is asked before an upload goes on;
 * this copy survives a restart so the phone knows there is something to ask about and can say how far it got.
 */
internal class PartSentLog(private val file: File?, private val now: () -> Long = System::currentTimeMillis) {
    private val held: MutableMap<String, PartSent> by lazy { load() }

    @Synchronized
    fun of(name: String): PartSent? = held[name]

    @Synchronized
    fun all(): List<PartSent> = held.values.toList()

    @Synchronized
    fun note(name: String, have: Long, total: Long) {
        held[name] = PartSent(name, have, total, now())
        save()
    }

    @Synchronized
    fun forget(name: String) {
        if (held.remove(name) != null) save()
    }

    @Synchronized
    fun keepOnly(names: Set<String>) {
        if (held.keys.retainAll(names)) save()
    }

    private fun load(): MutableMap<String, PartSent> {
        val lines = file?.takeIf { it.exists() }?.let { saved ->
            runCatching { saved.readLines() }
                .onFailure { Diag.warn("diagnostics", "how far each upload got could not be read", it) }
                .getOrNull()
        }
        return lines.orEmpty().mapNotNull(::parse).associateByTo(linkedMapOf()) { it.name }
    }

    private fun parse(line: String): PartSent? {
        val fields = line.split('\t')
        if (fields.size != FIELDS) return null
        val numbers = fields.drop(1).map { it.toLongOrNull() ?: return null }
        return PartSent(fields[0], numbers[0], numbers[1], numbers[2])
    }

    private fun save() {
        val target = file ?: return
        val temp = File(target.parentFile, target.name + ".tmp")
        runCatching {
            temp.writeText(held.values.joinToString("") { "${it.name}\t${it.have}\t${it.total}\t${it.atMs}\n" })
            if (!temp.renameTo(target)) error("rename of ${temp.name} failed")
        }.onFailure {
            temp.delete()
            Diag.warn("diagnostics", "how far each upload got could not be saved", it)
        }
    }

    companion object {
        /** The one dump that every waiting report shares. */
        const val STATE = "state"
        private const val FIELDS = 4
    }
}
