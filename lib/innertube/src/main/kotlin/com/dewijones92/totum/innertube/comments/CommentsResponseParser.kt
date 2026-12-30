package com.dewijones92.totum.innertube.comments

import com.dewijones92.totum.common.HttpUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal object CommentsResponseParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun findCommentsContinuation(body: String): String? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return null
        val section = findSection(root) ?: return null
        return firstToken(section)
    }

    fun parseComments(body: String): CommentsResult {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return CommentsResult.Failure("Unparseable comments response")
        val header = extractHeaderInfo(root)
        val continuation = extractContinuationToken(root, "reloadContinuationItemsCommand")
            ?: extractContinuationToken(root, "appendContinuationItemsAction")
        val mutations = root.path("frameworkUpdates", "entityBatchUpdate")?.arrayAt("mutations")
            ?: return CommentsResult.Success(
                comments = emptyList(),
                continuation = continuation,
                sortTokens = header.sortTokens,
                totalCountText = header.totalCountText,
            )
        val threads = extractThreadsInfo(root)
        val hearts = extractHeartStates(mutations)
        val parsed = mutations.mapNotNull { mutation ->
            (mutation as? JsonObject)?.path("payload", "commentEntityPayload")
                ?.toComment(wantReplies = false, hearts = hearts, threads = threads.metaById)
        }
        return CommentsResult.Success(
            comments = orderByThreads(parsed, threads.order),
            continuation = continuation,
            sortTokens = header.sortTokens,
            totalCountText = header.totalCountText,
        )
    }

    fun parseReplies(body: String): RepliesResult {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return RepliesResult.Failure("Unparseable replies response")
        val mutations = root.path("frameworkUpdates", "entityBatchUpdate")?.arrayAt("mutations")
            ?: return RepliesResult.Success(emptyList(), null)
        val hearts = extractHeartStates(mutations)
        val replies = mutations.mapNotNull { mutation ->
            (mutation as? JsonObject)?.path("payload", "commentEntityPayload")
                ?.toComment(wantReplies = true, hearts = hearts, threads = emptyMap())
        }
        val continuation = extractContinuationToken(root, "appendContinuationItemsAction")
        return RepliesResult.Success(replies, continuation)
    }

    private fun orderByThreads(parsed: List<Comment>, order: List<String>): List<Comment> {
        if (order.isEmpty()) return parsed
        val byId = parsed.associateByTo(linkedMapOf()) { it.id }
        val ordered = mutableListOf<Comment>()
        order.forEach { id -> byId.remove(id)?.let { ordered += it } }
        ordered += byId.values
        return ordered
    }

    private fun JsonObject.toComment(
        wantReplies: Boolean,
        hearts: Map<String, Boolean>,
        threads: Map<String, ThreadMeta>,
    ): Comment? {
        val properties = this["properties"] as? JsonObject ?: return null
        val level = properties.stringAt("replyLevel")?.toIntOrNull() ?: 0
        if (wantReplies == (level == 0)) return null
        val id = properties.stringAt("commentId") ?: return null
        val text = (properties["content"] as? JsonObject)?.stringAt("content") ?: ""
        val author = this["author"] as? JsonObject
        val toolbar = this["toolbar"] as? JsonObject
        val (publishedTime, edited) = parsePublishedTime(
            raw = properties.stringAt("publishedTime"),
            explicitEdited = properties.booleanAt("isEdited") == true,
        )
        val replyCountRaw = toolbar?.stringAt("replyCount")?.takeIf { it != "0" }
        val replyCount = replyCountRaw?.replace(",", "")?.toIntOrNull() ?: 0
        val threadMeta = threads[id]
        val hearted = resolveHearted(properties, toolbar, hearts)
        val pinned = threadMeta?.isPinned == true ||
            properties.booleanAt("isPinned") == true ||
            properties.stringAt("pinnedText") != null
        return Comment(
            id = id,
            author = author?.stringAt("displayName") ?: "",
            authorAvatarUrl = author?.stringAt("avatarThumbnailUrl")?.let(HttpUrl::parse),
            text = text,
            publishedTime = publishedTime,
            likeCount = toolbar?.stringAt("likeCountNotliked")?.takeIf { it != "0" },
            replyCount = replyCount,
            isCreator = author?.booleanAt("isCreator") ?: false,
            isVerified = author?.booleanAt("isVerified") ?: false,
            replyToken = threadMeta?.replyToken,
            isPinned = pinned,
            isHearted = hearted,
            isEdited = edited,
            replyCountText = replyCountRaw,
        )
    }

    private fun parsePublishedTime(raw: String?, explicitEdited: Boolean): Pair<String?, Boolean> {
        if (raw == null) return null to explicitEdited
        val hasMarker = EDITED_SUFFIX.containsMatchIn(raw)
        val cleaned = if (hasMarker) raw.replace(EDITED_SUFFIX, "").trim().ifBlank { null } else raw
        return cleaned to (explicitEdited || hasMarker)
    }

    private fun resolveHearted(
        properties: JsonObject,
        toolbar: JsonObject?,
        hearts: Map<String, Boolean>,
    ): Boolean {
        val key = properties.stringAt("toolbarStateKey")
        if (key != null && key in hearts) return hearts.getValue(key)
        return toolbar?.booleanAt("isHearted") == true || toolbar?.stringAt("heartActiveTooltip") != null
    }

    private fun findSection(node: JsonElement): JsonObject? {
        when (node) {
            is JsonObject -> {
                if (node.stringAt("sectionIdentifier") == COMMENTS_SECTION ||
                    node.stringAt("targetId") == COMMENTS_TARGET
                ) {
                    return node
                }
                node.values.forEach { child -> findSection(child)?.let { return it } }
            }
            is JsonArray -> node.forEach { child -> findSection(child)?.let { return it } }
            else -> Unit
        }
        return null
    }

    private fun firstToken(node: JsonElement): String? {
        when (node) {
            is JsonObject -> {
                (node["continuationCommand"] as? JsonObject)?.stringAt("token")?.let { return it }
                node.values.forEach { child -> firstToken(child)?.let { return it } }
            }
            is JsonArray -> node.forEach { child -> firstToken(child)?.let { return it } }
            else -> Unit
        }
        return null
    }

    private const val COMMENTS_SECTION = "comment-item-section"
    private const val COMMENTS_TARGET = "comments-section"
    private val EDITED_SUFFIX = Regex("""\s*\(edited\)\s*$""", RegexOption.IGNORE_CASE)
}
