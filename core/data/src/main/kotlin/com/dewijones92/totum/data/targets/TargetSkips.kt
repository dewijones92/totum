package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.sponsorblock.SponsorBlockSegmentSource
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.milliseconds

@Serializable
public data class TargetSegment(val startMs: Long, val endMs: Long, val category: String? = null)

@Serializable
public data class TargetSkipped(val fromMs: Long, val toMs: Long, val count: Int, val category: String? = null)

@Serializable
public data class TargetSkips(
    val categories: List<String>? = null,
    val segments: List<TargetSegment> = emptyList(),
    val last: TargetSkipped? = null,
)

public val TargetState.skipSegments: List<SkipSegment>
    get() = skips?.segments.orEmpty().mapNotNull { it.toSkipSegment() }

public fun SkipSegment.toTarget(): TargetSegment =
    TargetSegment(start.inWholeMilliseconds, end.inWholeMilliseconds, category?.id)

private fun TargetSegment.toSkipSegment(): SkipSegment? = if (startMs < 0 || endMs <= startMs) {
    null
} else {
    SkipSegment(startMs.milliseconds, endMs.milliseconds, category?.let(SkipCategory::fromId))
}

public fun Set<SkipCategory>.toWire(): List<String> = map { it.id }.sorted()

public fun skipCategoriesAsked(ids: List<String>?): Set<SkipCategory> =
    ids?.mapNotNullTo(LinkedHashSet()) { SkipCategory.fromId(it) } ?: SponsorBlockSegmentSource.DEFAULT_CATEGORIES
