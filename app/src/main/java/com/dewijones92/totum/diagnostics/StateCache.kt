package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import java.io.File

internal class StateCache(
    private val file: File?,
    private val now: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    private val maxSaveBytes: Long = DEFAULT_MAX_SAVE_BYTES,
    private val partSent: (bytes: Long) -> Boolean = { false },
) {
    internal class Held(val bytes: ByteArray, val reused: Boolean, val ageMs: Long)

    private var inMemory: ByteArray? = null
    private var builtAtMs: Long = 0

    suspend fun bytes(build: suspend () -> ByteArray?): Held? {
        held()?.let { return it }
        val built = build() ?: return null
        builtAtMs = now()
        inMemory = built
        save(built)
        return Held(built, reused = false, ageMs = 0)
    }

    fun clear() {
        inMemory = null
        file?.let {
            if (it.exists() && it.delete()) {
                Diag.log(
                    "diagnostics",
                    "saved state ${it.name} deleted: no state is owed any more"
                )
            }
        }
    }

    private fun held(): Held? {
        val saved = file
        if (saved == null) {
            val memory = inMemory ?: return null
            return Held(memory, reused = true, ageMs = now() - builtAtMs)
        }
        if (!saved.exists()) return null
        val age = now() - saved.lastModified()
        val length = saved.length()
        val goingOn = age > maxAgeMs && partSent(length)
        if (goingOn) {
            Diag.log(
                "diagnostics",
                "saved state ${saved.name} is ${age / MS_PER_MINUTE} minutes old but part-sent, so its bytes go on",
            )
        }
        if (length == 0L || (age > maxAgeMs && !goingOn)) {
            Diag.log(
                "diagnostics",
                "saved state ${saved.name} not used: " +
                    if (length == 0L) "it is empty" else "it is ${age / MS_PER_MINUTE} minutes old",
            )
            return null
        }
        val bytes = runCatching { saved.readBytes() }.getOrElse { error ->
            Diag.warn("diagnostics", "saved state ${saved.name} could not be read", error)
            return null
        }
        Diag.log(
            "diagnostics",
            "saved state ${saved.name} reused: ${bytes.size} bytes, ${age / MS_PER_MINUTE} minutes old, " +
                "not built again",
        )
        return Held(bytes, reused = true, ageMs = age)
    }

    private fun save(bytes: ByteArray) {
        val target = file ?: return
        if (bytes.size > maxSaveBytes) {
            Diag.log(
                "diagnostics",
                "state of ${bytes.size} bytes is more than the $maxSaveBytes bytes worth saving; " +
                    "it goes now or is built again",
            )
            return
        }
        val temp = File(target.parentFile, target.name + ".tmp")
        runCatching {
            target.parentFile?.mkdirs()
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) error("rename of ${temp.name} failed")
        }.onSuccess {
            Diag.log(
                "diagnostics",
                "state of ${bytes.size} bytes saved to ${target.name}; later attempts will not rebuild it"
            )
        }.onFailure { error ->
            temp.delete()
            Diag.warn("diagnostics", "state could not be saved to ${target.name}; it is built again next time", error)
        }
    }

    companion object {
        const val DEFAULT_MAX_AGE_MS = 3L * 60 * 60 * 1000
        const val DEFAULT_MAX_SAVE_BYTES = 12L * 1024 * 1024
        const val MS_PER_MINUTE = 60_000L
    }
}
