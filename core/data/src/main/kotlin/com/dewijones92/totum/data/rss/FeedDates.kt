package com.dewijones92.totum.data.rss

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

public object FeedDates {

    public fun parse(text: String): Instant? {
        val cleaned = tidy(text)
        if (cleaned.isEmpty()) return null
        return runCatching { rfc822(cleaned) ?: iso(cleaned) }.getOrNull()
    }

    private fun tidy(text: String): String = text
        .replace(COMMENT, " ")
        .replace(SPACES, " ")
        .trim()

    private fun rfc822(text: String): Instant? {
        val found = RFC_822.matchEntire(text) ?: return null
        fun part(name: String): String = found.groups[name]?.value.orEmpty()
        val month = monthOf(part("month")) ?: return null
        val offset = offsetOf(part("zone").trim()) ?: return null
        return runCatching {
            LocalDateTime.of(
                fullYear(part("year")),
                month,
                part("day").toInt(),
                part("hour").toInt(),
                part("minute").toInt(),
                part("second").ifEmpty { "0" }.toInt(),
            ).toInstant(offset)
        }.getOrNull()
    }

    private fun iso(text: String): Instant? {
        if (!ISO_START.containsMatchIn(text)) return null
        val upper = text.uppercase(Locale.ROOT)
        if (DATE_ONLY.matches(upper)) return LocalDate.parse(upper).atStartOfDay().toInstant(ZoneOffset.UTC)
        val shaped = OFFSET_WITHOUT_COLON.replace(upper.replaceFirst(' ', 'T'), "$1:$2")
        val parsed = DateTimeFormatter.ISO_DATE_TIME.parseBest(shaped, OffsetDateTime::from, LocalDateTime::from)
        return when (parsed) {
            is OffsetDateTime -> parsed.toInstant()
            is LocalDateTime -> parsed.toInstant(ZoneOffset.UTC)
            else -> null
        }
    }

    private fun monthOf(name: String): Int? {
        val lower = name.lowercase(Locale.ROOT)
        if (lower.length < MONTH_PREFIX) return null
        val index = MONTHS.indexOfFirst { it.startsWith(lower) }
        return index.takeIf { it >= 0 }?.plus(1)
    }

    private fun fullYear(text: String): Int {
        val year = text.toInt()
        return when (text.length) {
            TWO_DIGITS -> if (year < TWO_DIGIT_PIVOT) CENTURY_2000 + year else CENTURY_1900 + year
            THREE_DIGITS -> CENTURY_1900 + year
            else -> year
        }
    }

    private fun offsetOf(zone: String): ZoneOffset? {
        val lower = zone.lowercase(Locale.ROOT)
        if (lower.isEmpty()) return ZoneOffset.UTC
        NAMED_ZONES[lower]?.let { return ZoneOffset.ofHours(it) }
        val numeric = NUMERIC_ZONE.matchEntire(lower) ?: return null
        val (sign, hours, minutes) = numeric.destructured
        val seconds = hours.toInt() * SECONDS_PER_HOUR + minutes.ifEmpty { "0" }.toInt() * SECONDS_PER_MINUTE
        return runCatching { ZoneOffset.ofTotalSeconds(if (sign == "-") -seconds else seconds) }.getOrNull()
    }

    private val COMMENT = Regex("""\([^)]*\)""")
    private val SPACES = Regex("""[\s ]+""")
    private val RFC_822 = Regex(
        """^(?:[a-z]+\.?,? )?(?<day>\d{1,2})[ -](?<month>[a-z]{3,9})\.?[ -](?<year>\d{2,4}) """ +
            """(?<hour>\d{1,2}):(?<minute>\d{2})(?::(?<second>\d{2}))?(?:[.,]\d+)?(?<zone>.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val ISO_START = Regex("""^\d{4}-\d{2}-\d{2}""")
    private val DATE_ONLY = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val OFFSET_WITHOUT_COLON = Regex("""([+-]\d{2})(\d{2})$""")
    private val NUMERIC_ZONE = Regex("""^(?:gmt|utc|ut)?([+-])(\d{1,2}):?(\d{2})?$""")

    private val MONTHS = listOf(
        "january", "february", "march", "april", "may", "june",
        "july", "august", "september", "october", "november", "december",
    )

    private val NAMED_ZONES: Map<String, Int> = mapOf(
        "z" to 0, "gmt" to 0, "ut" to 0, "utc" to 0, "wet" to 0,
        "est" to -5, "edt" to -4, "cst" to -6, "cdt" to -5,
        "mst" to -7, "mdt" to -6, "pst" to -8, "pdt" to -7,
        "akst" to -9, "akdt" to -8, "hst" to -10,
        "bst" to 1, "west" to 1, "cet" to 1, "cest" to 2, "eet" to 2, "eest" to 3,
        "jst" to 9, "aest" to 10, "aedt" to 11, "nzst" to 12, "nzdt" to 13,
    )

    private const val MONTH_PREFIX = 3
    private const val TWO_DIGITS = 2
    private const val THREE_DIGITS = 3
    private const val TWO_DIGIT_PIVOT = 50
    private const val CENTURY_2000 = 2000
    private const val CENTURY_1900 = 1900
    private const val SECONDS_PER_HOUR = 3600
    private const val SECONDS_PER_MINUTE = 60
}
