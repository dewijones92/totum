package com.dewijones92.totum.family

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.family.Adopted
import com.dewijones92.totum.data.family.AdoptedInMemory
import com.dewijones92.totum.data.family.AdoptedMemory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** An [AdoptedMemory] that a page can watch. */
class WatchedAdopted(
    private val kept: AdoptedMemory = AdoptedInMemory(),
    /** People name a device after themselves, so what hides names has to know these. */
    private val hide: (List<String>) -> Unit = {},
) : AdoptedMemory {
    private val now = MutableStateFlow(kept.all().also { all -> hide(all.map { it.name }) })
    val agreed: StateFlow<List<Adopted>> = now.asStateFlow()

    override fun all(): List<Adopted> = now.value

    @Synchronized
    override fun keep(adopted: Adopted) {
        hide(listOf(adopted.name))
        kept.keep(adopted)
        now.value = kept.all()
    }

    @Synchronized
    override fun forget(id: String) {
        kept.forget(id)
        now.value = kept.all()
    }
}

/** Agreements with other devices, with their secrets. They are in no backup, no report and no state dump. */
class PrefsAdopted(context: Context, private val key: String, file: String = FILE) : AdoptedMemory {
    @Serializable
    private data class Kept(
        val id: String,
        val name: String,
        val secret: String,
        val signIn: String? = null,
        val missingSinceMs: Long? = null,
    )

    private val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    @Synchronized
    override fun all(): List<Adopted> = try {
        json.decodeFromString(kind, prefs.getString(key, null) ?: "[]")
            .map { Adopted(it.id, it.name, it.secret, it.signIn, it.missingSinceMs) }
    } catch (_: SerializationException) {
        Diag.warn("family", "dewidebug the agreements under $key cannot be read, so there are none")
        emptyList()
    }

    @Synchronized
    override fun keep(adopted: Adopted) = save(all().filterNot { it.id == adopted.id } + adopted)

    @Synchronized
    override fun forget(id: String) = save(all().filterNot { it.id == id })

    private fun save(all: List<Adopted>) {
        val kept = all.map { Kept(it.id, it.name, it.secret, it.signIn, it.missingSinceMs) }
        prefs.edit { putString(key, json.encodeToString(kind, kept)) }
    }

    companion object {
        const val FILE = "totum_family"
        const val DEVICES = "devices"
        const val CONTROLLER = "controller"
        private val json = Json { ignoreUnknownKeys = true }
        private val kind = ListSerializer(Kept.serializer())
    }
}
