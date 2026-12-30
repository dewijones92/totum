package com.dewijones92.totum.data.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One change to Totum. [words] tells it in plain words, and is null when only its [title] is known (ADR 356). */
public data class NewChange(
    val title: String,
    val version: AppVersion,
    val merged: Instant,
    val kind: ChangeKind,
    val noticeable: Boolean,
    val words: PlainWords? = null,
)

public data class PlainWords(
    val now: String,
    val before: String,
    val why: String,
    val steps: List<String> = emptyList(),
    val tryThis: String? = null,
)

/** In the order in which a day's changes are told. */
public enum class ChangeKind { NEW, CURE, OTHER }

/** What the card tells after an update: the first few, how many more there are, and how many nobody will notice. */
public data class NewSince(val told: List<NewChange>, val more: Int, val unnoticed: Int)

/** The list that the release of [version] carries. */
public data class NewsList(val version: AppVersion?, val changes: List<NewChange>)

/** A `whats-new.json`, or null when it is not one this version can read. */
public fun newsListFrom(text: String): NewsList? = runCatching {
    val list = Json.parseToJsonElement(text).jsonObject
    if ((list["format"] as? JsonPrimitive)?.intOrNull != FORMAT) return null
    NewsList(
        version = list.text("version")?.let(AppVersion::parse),
        changes = list.getValue("changes").jsonArray.mapNotNull { (it as? JsonObject)?.let(::changeFrom) },
    )
}.getOrNull()

/** For a release without a list: the lines of its notes, which know no day and no plain words. */
public fun changesFromNotes(notes: String?, version: AppVersion): List<NewChange> = whatsNewLines(notes).map { line ->
    NewChange(line, version, Instant.EPOCH, ChangeKind.OTHER, noticeable = true)
}

public fun List<NewChange>.newSince(
    lastSeen: AppVersion?,
    installed: AppVersion,
    zone: ZoneId,
    most: Int = MOST_ON_THE_CARD,
): NewSince {
    val new = filter { change ->
        if (lastSeen == null) change.version == installed else change.version > lastSeen && change.version <= installed
    }
    val seen = new.filter { it.noticeable }.biggestFirst(zone)
    return NewSince(seen.take(most), more = (seen.size - most).coerceAtLeast(0), unnoticed = new.size - seen.size)
}

/** The newest day first, and in each day what is new before what is repaired. */
public fun List<NewChange>.byDay(zone: ZoneId): Map<LocalDate, List<NewChange>> =
    biggestFirst(zone).groupBy { it.merged.atZone(zone).toLocalDate() }

private fun List<NewChange>.biggestFirst(zone: ZoneId): List<NewChange> = sortedWith(
    compareByDescending<NewChange> { it.merged.atZone(zone).toLocalDate() }
        .thenBy { it.kind }
        .thenByDescending { it.merged },
)

private fun changeFrom(change: JsonObject): NewChange? {
    val title = change.text("title", MOST_IN_A_TITLE) ?: return null
    val version = change.text("in", MOST_IN_A_TITLE)?.let(AppVersion::parse) ?: return null
    val merged = runCatching { Instant.parse(change.text("merged", MOST_IN_A_TITLE)) }.getOrNull() ?: return null
    val words = wordsFrom(change)
    val type = change.text("kind", MOST_IN_A_TITLE).orEmpty()
    return NewChange(
        title = if (words == null) readableSubject(title) else "${emojiOf(type)} $title",
        version = version,
        merged = merged,
        kind = when (type) {
            "feat" -> ChangeKind.NEW
            "fix", "perf" -> ChangeKind.CURE
            else -> ChangeKind.OTHER
        },
        noticeable = (change["noticeable"] as? JsonPrimitive)?.booleanOrNull ?: false,
        words = words,
    )
}

private fun wordsFrom(change: JsonObject): PlainWords? {
    return PlainWords(
        now = change.text("now") ?: return null,
        before = change.text("before") ?: return null,
        why = change.text("why") ?: return null,
        steps = (change["steps"] as? JsonArray).orEmpty().take(MOST_STEPS).mapNotNull { plain(it as? JsonPrimitive) },
        tryThis = change.text("tryThis"),
    )
}

private fun JsonObject.text(name: String, most: Int = MOST_IN_A_TEXT): String? =
    plain(get(name) as? JsonPrimitive, most)

/** The words come from public comments, so nothing in them may turn the writing around or grow without end. */
private fun plain(value: JsonPrimitive?, most: Int = MOST_IN_A_TEXT): String? =
    value?.takeIf { it.isString }?.contentOrNull
        ?.replace(NOT_SHOWN, " ")?.replace(SPACES, " ")?.trim()
        ?.let { if (it.length <= most) it else it.take(most).trimEnd() + "…" }
        ?.ifEmpty { null }

private val NOT_SHOWN = Regex("""[\p{Cc}\p{Cf}&&[^\u200D]]""")
private val SPACES = Regex("""\s+""")
private const val FORMAT = 1
private const val MOST_ON_THE_CARD = 8
private const val MOST_IN_A_TITLE = 200
private const val MOST_IN_A_TEXT = 1_200
private const val MOST_STEPS = 10
