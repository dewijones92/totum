package com.dewijones92.totum.cli.serve.jellyfin

import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.cli.serve.filing.JellyfinReply
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.jellyfin.JELLYFIN_ID
import com.dewijones92.totum.data.jellyfin.JellyfinProgress
import com.dewijones92.totum.data.jellyfin.JellyfinResume
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.time.Instant

internal class JellyfinProgressSync(
    private val jellyfin: Jellyfin,
    private val userHint: String?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    private var user: String? = null

    /** [Whose.Nobody] is for the owner to change. [Whose.NoAnswer] passes by itself, so it is worth asking again. */
    sealed interface Whose {
        data class User(val id: String) : Whose
        data object Nobody : Whose
        data object NoAnswer : Whose
    }

    fun whose(): Whose {
        user?.let { return Whose.User(it) }
        return resolveUser().also { if (it is Whose.User) user = it.id }
    }

    fun userId(): String? = (whose() as? Whose.User)?.id

    private fun resolveUser(): Whose {
        val body = jellyfin.get("/Users") ?: return Whose.NoAnswer.also {
            Diag.warn(TAG, "the Jellyfin users could not be listed, so no progress is synced")
        }
        val users = runCatching { Json.parseToJsonElement(body).jsonArray }.getOrNull()
            ?: return Whose.NoAnswer.also { Diag.warn(TAG, "the Jellyfin user list made no sense") }
        val enabled = users.mapNotNull { it as? JsonObject }.filter { !it.disabled() }
        val named = userHint?.takeIf { it.isNotBlank() }?.let { hint ->
            enabled.firstOrNull { it.text("Id").equals(hint, ignoreCase = true) || it.text("Name").equals(hint, true) }
        }
        val chosen = named ?: enabled.singleOrNull()
        if (chosen == null) {
            Diag.warn(
                TAG,
                "no single Jellyfin user to sync with: ${enabled.size} enabled, TOTUM_JELLYFIN_USER " +
                    "${if (userHint.isNullOrBlank()) "not set" else "matched none"}; set it to the user's name",
            )
            return Whose.Nobody
        }
        val id = chosen.text("Id") ?: return Whose.NoAnswer
        val how = if (named != null) "named" else "the only one"
        Diag.log(TAG, "progress syncs with the Jellyfin user ${chosen.text("Name")} ($id), $how")
        return Whose.User(id)
    }

    fun read(ids: List<String>): List<JellyfinProgress>? {
        val uid = userId() ?: return null
        val valid = ids.filter { JELLYFIN_ID.matches(it) }.take(MAX_IDS)
        if (valid.isEmpty()) return emptyList()
        val body = jellyfin.get("/Items?Ids=${valid.joinToString(",")}&UserId=$uid&EnableUserData=true")
            ?: return null
        val items = runCatching { Json.parseToJsonElement(body).jsonObject["Items"]?.jsonArray }.getOrNull()
            ?: return null.also { Diag.warn(TAG, "Jellyfin's item answer made no sense") }
        val rows = items.mapNotNull { (it as? JsonObject)?.let(::progressOf) }
        Diag.log(TAG, "read ${rows.size} of ${valid.size} position(s) from Jellyfin for user $uid: $rows")
        return rows
    }

    fun write(sent: JellyfinProgress): JellyfinProgress? {
        val uid = userId() ?: return null
        if (!JELLYFIN_ID.matches(sent.id)) return null
        val held = read(listOf(sent.id)) ?: return null.also {
            Diag.warn(TAG, "not written: Jellyfin's own position could not be read, and it may be newer [phone=$sent]")
        }
        val current = held.firstOrNull { it.id == sent.id }
        if (current != null && newerElsewhere(sent, current)) {
            Diag.log(
                TAG,
                "not written: Jellyfin's position is newer [phone=$sent jellyfin=$current]; " +
                    "the phone is told Jellyfin's",
            )
            return current
        }
        val at = Instant.ofEpochMilli(sent.atMs.takeIf { it > 0 } ?: clock()).toString()
        val body = JsonObject(
            mapOf(
                "PlaybackPositionTicks" to JsonPrimitive(sent.positionMs * TICKS_PER_MS),
                "Played" to JsonPrimitive(sent.played),
                "LastPlayedDate" to JsonPrimitive(at),
            ),
        ).toString()
        val reply = post(uid, sent.id, body)
        if (reply == null || !reply.ok) {
            val said = "${reply?.code ?: "unreachable"} ${reply?.body?.take(LOGGED).orEmpty()}"
            Diag.warn(TAG, "Jellyfin did not take ${sent.id}'s position: $said")
            return null
        }
        Diag.log(TAG, "wrote ${sent.id} to Jellyfin [phone=$sent previous=$current]")
        return read(listOf(sent.id))?.firstOrNull { it.id == sent.id } ?: sent
    }

    private fun post(uid: String, id: String, body: String): JellyfinReply? {
        val first = jellyfin.call("/UserItems/$id/UserData?userId=$uid", body, TAG)
        if (first == null || (first.code != NOT_FOUND && first.code != METHOD_NOT_ALLOWED)) return first
        Diag.log(TAG, "Jellyfin answered ${first.code} to /UserItems; trying the older /Users/$uid/Items route")
        return jellyfin.call("/Users/$uid/Items/$id/UserData", body, TAG)
    }

    private fun newerElsewhere(sent: JellyfinProgress, current: JellyfinProgress): Boolean {
        val same = sent.played == current.played &&
            kotlin.math.abs(sent.positionMs - current.positionMs) < JellyfinResume.CLOSE_ENOUGH_MS
        return !same && current.atMs > sent.atMs
    }

    private fun progressOf(item: JsonObject): JellyfinProgress? {
        val id = item.text("Id") ?: return null
        val data = item["UserData"] as? JsonObject
        val ticks = data?.get("PlaybackPositionTicks")?.longValue() ?: 0L
        val runTime = item["RunTimeTicks"]?.longValue()
        val last = data?.text("LastPlayedDate")
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
        return JellyfinProgress(
            id = id,
            positionMs = ticks / TICKS_PER_MS,
            durationMs = runTime?.let { it / TICKS_PER_MS },
            played = (data?.get("Played") as? JsonPrimitive)?.booleanOrNull ?: false,
            atMs = last,
        )
    }

    private fun JsonObject.disabled(): Boolean =
        ((this["Policy"] as? JsonObject)?.get("IsDisabled") as? JsonPrimitive)?.booleanOrNull == true

    private fun JsonObject.text(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.ifBlank { null }

    private fun JsonElement.longValue(): Long? = (this as? JsonPrimitive)?.longOrNull

    private companion object {
        const val TAG = "jellyfin-progress"
        const val TICKS_PER_MS = 10_000L
        const val MAX_IDS = 50
        const val NOT_FOUND = 404
        const val METHOD_NOT_ALLOWED = 405
        const val LOGGED = 200
    }
}
