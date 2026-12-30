package com.dewijones92.totum.data.sponsorblock

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

/** Port for looking up skip-worthy segments of a video. */
public fun interface SkipSegmentSource {
    /** Segments for [videoId]; empty when there are none or lookup fails (fail-open enhancement). */
    public suspend fun segmentsFor(videoId: String): List<SkipSegment>
}

/**
 * SponsorBlock-backed [SkipSegmentSource] (community-crowdsourced segments,
 * keyless API). Any failure — network, 404 (no segments), unparseable body —
 * yields an empty list: skipping is an enhancement, never a blocker.
 *
 * SponsorBlock is never told which video it is: it gets the first letters of the id's hash and answers with
 * every video that shares them (ADR 16). Only the entry with exactly this id counts, and no other is logged.
 */
public class SponsorBlockSegmentSource(
    private val fetcher: HttpTextFetcher,
    /** Read per request, so changing the setting takes effect on the next video. */
    private val categories: () -> Set<SkipCategory> = { DEFAULT_CATEGORIES },
) : SkipSegmentSource, FreshSkipSegments {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun segmentsFor(videoId: String): List<SkipSegment> =
        (lookup(videoId) as? SegmentLookup.Answered)?.segments.orEmpty()

    override suspend fun lookup(videoId: String): SegmentLookup = lookup(videoId, categories())

    public suspend fun lookup(videoId: String, enabled: Set<SkipCategory>): SegmentLookup {
        if (enabled.isEmpty()) return SegmentLookup.Answered(emptyList())
        val query = enabled.joinToString("&") { "category=${it.id}" }
        val url = HttpUrl.of("https://sponsor.ajay.app/api/skipSegments/${hashStart(videoId)}?$query")

        val body = when (val fetched = fetcher.fetch(url)) {
            is FetchResult.Success -> fetched.body
            is FetchResult.Failure ->
                return if (fetched.httpStatus == HTTP_NOT_FOUND) {
                    SegmentLookup.Answered(emptyList())
                } else {
                    SegmentLookup.Unavailable(fetched.detail)
                }
        }

        val segments = parse(body, videoId) ?: return SegmentLookup.Unavailable("unparseable reply")
        return SegmentLookup.Answered(segments)
    }

    /** Null when the reply is not one; empty when it is, and this video is not in it. */
    private fun parse(body: String, videoId: String): List<SkipSegment>? =
        runCatching {
            json.parseToJsonElement(body).jsonArray
                .map { it.jsonObject }
                .filter { it.getValue("videoID").jsonPrimitive.content == videoId }
                .flatMap { it.getValue("segments").jsonArray.mapNotNull(::segment) }
        }.getOrNull()

    private fun segment(element: JsonElement): SkipSegment? {
        val pair = element.jsonObject["segment"]?.jsonArray ?: return null
        val start = pair.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return null
        val end = pair.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return null
        val category = element.jsonObject["category"]?.jsonPrimitive?.contentOrNull
        if (end <= start || start < 0) return null
        return SkipSegment(start.seconds, end.seconds, category?.let(SkipCategory::fromId))
    }

    private fun hashStart(videoId: String): String =
        MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
            .take(HASH_LETTERS)

    public companion object {
        private const val HTTP_NOT_FOUND = 404

        /** The fewest SponsorBlock takes, and what its page recommends: about a dozen videos share them. */
        private const val HASH_LETTERS = 5

        /**
         * On unless you say otherwise: the unambiguous "not the content" categories.
         * The rest exist but are opinionated — an intro or a recap is content to some
         * people — so they are offered rather than assumed.
         */
        public val DEFAULT_CATEGORIES: Set<SkipCategory> = setOf(
            SkipCategory.SPONSOR,
            SkipCategory.SELF_PROMO,
            SkipCategory.INTERACTION,
            SkipCategory.OUTRO,
        )
    }
}
