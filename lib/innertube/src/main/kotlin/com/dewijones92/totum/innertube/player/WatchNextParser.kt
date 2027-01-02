package com.dewijones92.totum.innertube.player

import com.dewijones92.totum.common.formatViewCount
import com.dewijones92.totum.common.isYouTubeChannelId
import com.dewijones92.totum.common.viewCountFromLongText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

public data class WatchNextDetails(
    val title: String,
    val author: String?,
    val channelId: String?,
    val description: String? = null,
    val publishedOn: LocalDate? = null,
    val publishedAgo: String? = null,
    val viewsText: String? = null,
)

public data class ChannelCredit(val channelId: String, val name: String)

public data class WatchNextFacts(
    val description: String?,
    val publishedOn: LocalDate?,
    val viewsText: String?,
    val publishedAgo: String? = null,
    val title: String? = null,
    val author: String? = null,
    val channelId: String? = null,
)

@Suppress("TooManyFunctions")
public object WatchNextParser {
    private val json = Json { ignoreUnknownKeys = true }

    public fun details(body: String, videoId: String): WatchNextDetails? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return null
        val metadata = root.objectsNamed("videoMetadataRenderer")
            .firstOrNull { it.text("videoId") == videoId } ?: return null
        val facts = root.facts()
        val owner = (metadata["owner"] as? JsonObject)?.get("videoOwnerRenderer") as? JsonObject
        return WatchNextDetails(
            title = metadata.readable("title") ?: return null,
            author = owner?.readable("title"),
            channelId = ((owner?.get("navigationEndpoint") as? JsonObject)?.get("browseEndpoint") as? JsonObject)
                ?.text("browseId"),
            description = facts.description,
            publishedOn = facts.publishedOn,
            publishedAgo = metadata.readable("dateText")?.takeIf { it.endsWith(" ago") } ?: facts.publishedAgo,
            viewsText = facts.viewsText,
        )
    }

    public fun channelCredits(body: String): List<ChannelCredit> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val owner = root.objectsNamed("videoOwnerRenderer").firstOrNull() ?: return emptyList()
        val collaborators = owner.collaborators()
        if (collaborators.isNotEmpty()) return collaborators
        val id = owner.objectsNamed("browseEndpoint").firstNotNullOfOrNull { it.channelId() } ?: return emptyList()
        val name = owner.readable("title") ?: return emptyList()
        return listOf(ChannelCredit(id, name))
    }

    private fun JsonObject.collaborators(): List<ChannelCredit> =
        objectsNamed("listItemViewModel").mapNotNull { item ->
            val name = item.readable("title") ?: return@mapNotNull null
            val id = item.objectsNamed("browseEndpoint").firstNotNullOfOrNull { it.channelId() }
                ?: return@mapNotNull null
            ChannelCredit(id, name)
        }.distinctBy { it.channelId }.toList()

    private fun JsonObject.channelId(): String? = text("browseId")?.takeIf { it.isYouTubeChannelId() }

    public fun facts(body: String): WatchNextFacts? =
        runCatching { json.parseToJsonElement(body) }.getOrNull()?.facts()

    private fun JsonElement.facts(): WatchNextFacts {
        val owner = objectsNamed("videoOwnerRenderer").firstOrNull()
        val title = objectsNamed("videoPrimaryInfoRenderer").firstNotNullOfOrNull { it.readable("title") }
            ?: objectsNamed("videoMetadataRenderer").firstNotNullOfOrNull { it.readable("title") }
        val channelId = owner?.objectsNamed("browseEndpoint")?.firstNotNullOfOrNull { it.channelId() }
        return WatchNextFacts(
            description = description(),
            publishedOn = publishedOn(),
            viewsText = viewsText(),
            publishedAgo = publishedAgo(),
            title = title,
            author = owner?.readable("title"),
            channelId = channelId,
        )
    }

    private fun JsonElement.publishedAgo(): String? =
        objectsNamed("videoPrimaryInfoRenderer").firstNotNullOfOrNull { it.readable("relativeDateText") }
            ?.takeIf { it.endsWith(" ago") }

    private fun JsonElement.viewsText(): String? {
        val renderers = objectsNamed("videoViewCountRenderer")
        renderers.firstNotNullOfOrNull { it.readable("shortViewCount") }?.takeIf { VIEWS_WORD in it }?.let { return it }
        val long = renderers.firstNotNullOfOrNull { it.readable("viewCount") }
            ?: objectsNamed("videoDescriptionHeaderRenderer").firstNotNullOfOrNull { it.readable("views") }
        return long?.let(::viewCountFromLongText)?.let(::formatViewCount)
    }

    private const val VIEWS_WORD = "view"

    private fun JsonElement.publishedOn(): LocalDate? {
        val text = objectsNamed("videoPrimaryInfoRenderer").firstNotNullOfOrNull { it.readable("dateText") }
            ?: objectsNamed("videoDescriptionHeaderRenderer").firstNotNullOfOrNull { it.readable("publishDate") }
            ?: objectsNamed("videoMetadataRenderer").firstNotNullOfOrNull { it.readable("dateText") }
            ?: return null
        return DATE_FORMATS.firstNotNullOfOrNull { format -> dateIn(text, format) }
    }

    private fun dateIn(text: String, format: DateTimeFormatter): LocalDate? =
        text.indices.asSequence().filter { it == 0 || text[it - 1] == ' ' }.firstNotNullOfOrNull { start ->
            runCatching { LocalDate.parse(text.substring(start).trim(), format) }.getOrNull()
        }

    private val DATE_FORMATS = listOf("MMM d, yyyy", "d MMM yyyy", "MMMM d, yyyy", "d MMMM yyyy")
        .map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    private fun JsonElement.description(): String? =
        objectsNamed("videoSecondaryInfoRenderer").firstNotNullOfOrNull { it.anyDescription() } ?: anyDescription()

    private fun JsonElement.anyDescription(): String? = DESCRIPTION_KEYS.firstNotNullOfOrNull { key ->
        objectsHaving(key).firstNotNullOfOrNull { it.readable(key) }
    }

    private fun JsonElement.objectsHaving(key: String): Sequence<JsonObject> = sequence {
        when (val node = this@objectsHaving) {
            is JsonObject -> {
                if (key in node) yield(node)
                node.values.forEach { yieldAll(it.objectsHaving(key)) }
            }
            is JsonArray -> node.forEach { yieldAll(it.objectsHaving(key)) }
            else -> Unit
        }
    }

    private val DESCRIPTION_KEYS = listOf(
        "descriptionBodyText",
        "attributedDescription",
        "attributedDescriptionBodyText"
    )

    private fun JsonElement.objectsNamed(name: String): Sequence<JsonObject> = sequence {
        when (val node = this@objectsNamed) {
            is JsonObject -> {
                (node[name] as? JsonObject)?.let { yield(it) }
                node.values.forEach { yieldAll(it.objectsNamed(name)) }
            }
            is JsonArray -> node.forEach { yieldAll(it.objectsNamed(name)) }
            else -> Unit
        }
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.ifBlank { null }

    private fun JsonObject.readable(key: String): String? {
        val node = this[key] as? JsonObject ?: return null
        node.text("simpleText")?.let { return it }
        node.text("content")?.let { return it }
        val runs = node["runs"] as? JsonArray ?: return null
        return runs.joinToString("") { (it as? JsonObject)?.text("text").orEmpty() }.ifBlank { null }
    }
}
