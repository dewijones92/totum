package com.dewijones92.totum.innertube.comments

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

internal data class ThreadMeta(
    val replyToken: String? = null,
    val isPinned: Boolean = false,
)

internal data class ThreadsInfo(
    val order: List<String>,
    val metaById: Map<String, ThreadMeta>,
)

internal data class HeaderInfo(
    val sortTokens: Map<CommentSort, String>,
    val totalCountText: String?,
)

internal fun JsonObject.path(vararg keys: String): JsonObject? {
    var current: JsonObject? = this
    for (key in keys) current = current?.get(key) as? JsonObject
    return current
}

internal fun JsonObject.arrayAt(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonObject.stringAt(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }

internal fun JsonObject.booleanAt(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

internal fun extractThreadsInfo(node: JsonElement): ThreadsInfo {
    val order = mutableListOf<String>()
    val meta = mutableMapOf<String, ThreadMeta>()
    walkThreads(node, order, meta)
    return ThreadsInfo(order = order, metaById = meta)
}

private fun walkThreads(
    current: JsonElement,
    order: MutableList<String>,
    meta: MutableMap<String, ThreadMeta>,
) {
    when (current) {
        is JsonObject -> {
            (current["commentThreadRenderer"] as? JsonObject)?.let { recordThread(it, order, meta) }
            current.values.forEach { walkThreads(it, order, meta) }
        }
        is JsonArray -> current.forEach { walkThreads(it, order, meta) }
        else -> Unit
    }
}

private fun recordThread(
    thread: JsonObject,
    order: MutableList<String>,
    meta: MutableMap<String, ThreadMeta>,
) {
    val viewModel = thread.path("commentViewModel", "commentViewModel")
    val id = viewModel?.stringAt("commentId") ?: return
    if (id !in meta) order += id
    val firstReply = thread.path("replies", "commentRepliesRenderer")
        ?.arrayAt("contents")?.firstOrNull() as? JsonObject
    val token = firstReply
        ?.path("continuationItemRenderer", "continuationEndpoint", "continuationCommand")
        ?.stringAt("token")
        ?: firstReply
            ?.path("continuationItemRenderer", "button", "buttonRenderer", "command", "continuationCommand")
            ?.stringAt("token")
    val pinned = viewModel.stringAt("pinnedText") != null ||
        thread.path("comment", "commentRenderer", "pinnedCommentBadge") != null
    meta[id] = ThreadMeta(replyToken = token, isPinned = pinned)
}

internal fun extractHeartStates(mutations: JsonArray): Map<String, Boolean> {
    val states = mutableMapOf<String, Boolean>()
    mutations.forEach { mutation ->
        val payload = (mutation as? JsonObject)?.path("payload", "engagementToolbarStateEntityPayload")
            ?: return@forEach
        val key = payload.stringAt("key") ?: return@forEach
        val heartState = payload.stringAt("heartState") ?: return@forEach
        states[key] = heartState == HEARTED_STATE
    }
    return states
}

internal fun extractHeaderInfo(root: JsonObject): HeaderInfo {
    val header = findCommentsHeader(root) ?: return HeaderInfo(emptyMap(), null)
    val countObj = header.path("countText")
    val rawCount = countObj?.stringAt("simpleText")
        ?: countObj?.arrayAt("runs")?.mapNotNull { (it as? JsonObject)?.stringAt("text") }
            ?.joinToString("")?.ifBlank { null }
    val countText = rawCount?.trim()?.replace(COMMENTS_WORD_SUFFIX, "")?.trim()?.ifBlank { null }
    val items = header.path("sortMenu", "sortFilterSubMenuRenderer")?.arrayAt("subMenuItems")
    val sorts = linkedMapOf<CommentSort, String>()
    items?.forEachIndexed { index, element ->
        val item = element as? JsonObject ?: return@forEachIndexed
        val token = item.path("serviceEndpoint", "continuationCommand")?.stringAt("token")
            ?: item.path("continuation", "reloadContinuationData")?.stringAt("continuation")
            ?: return@forEachIndexed
        val sort = sortOf(item.stringAt("title"), index) ?: return@forEachIndexed
        sorts.putIfAbsent(sort, token)
    }
    return HeaderInfo(sortTokens = sorts, totalCountText = countText)
}

internal fun extractContinuationToken(root: JsonObject, actionKey: String): String? {
    val endpoints = root.arrayAt("onResponseReceivedEndpoints") ?: return null
    endpoints.forEach { endpoint ->
        val action = (endpoint as? JsonObject)?.path(actionKey) ?: return@forEach
        if (action.stringAt("targetId") == COMMENTS_HEADER_TARGET) return@forEach
        val items = action.arrayAt("continuationItems") ?: return@forEach
        items.forEach { item ->
            val renderer = (item as? JsonObject)?.get("continuationItemRenderer") as? JsonObject ?: return@forEach
            val token = renderer.path("continuationEndpoint", "continuationCommand")?.stringAt("token")
                ?: renderer.path("button", "buttonRenderer", "command", "continuationCommand")?.stringAt("token")
            if (token != null) return token
        }
    }
    return null
}

private fun findCommentsHeader(node: JsonElement): JsonObject? {
    when (node) {
        is JsonObject -> {
            (node["commentsHeaderRenderer"] as? JsonObject)?.let { return it }
            node.values.forEach { child -> findCommentsHeader(child)?.let { return it } }
        }
        is JsonArray -> node.forEach { child -> findCommentsHeader(child)?.let { return it } }
        else -> Unit
    }
    return null
}

private fun sortOf(title: String?, index: Int): CommentSort? {
    val lower = title?.lowercase().orEmpty()
    return when {
        "newest" in lower -> CommentSort.NEWEST
        "top" in lower -> CommentSort.TOP
        index == 0 -> CommentSort.TOP
        index == 1 -> CommentSort.NEWEST
        else -> null
    }
}

private const val HEARTED_STATE = "TOOLBAR_HEART_STATE_HEARTED"
private const val COMMENTS_HEADER_TARGET = "comments-section-header"
private val COMMENTS_WORD_SUFFIX = Regex("""\s+comments?$""", RegexOption.IGNORE_CASE)
