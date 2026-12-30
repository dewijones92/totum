package com.dewijones92.totum.domain

/**
 * Unambiguous codec and resolution synonyms shared by [FuzzyMatch] and release-quality parsing.
 *
 * Kept intentionally tight so ordinary words are never widened by surprise:
 * - `hevc`, `x265`, `h265` and `265` match one another (`h265` also matches normalised `H.265` / `H 265`).
 * - `avc`, `x264`, `h264` and `264` match one another (`h264` also matches normalised `H.264` / `H 264`).
 * - `4k`, `2160p` and `uhd` match one another.
 * - `1080p`, `1080i` and `fhd` match one another.
 * - Searching `hd` also finds `720p`, while searching `720p` stays narrow to `720p` so it does not match
 *   unrelated "Full HD" or "HDTV" releases.
 */
public object MediaSynonyms {
    public val HEVC_CODECS: Set<String> = setOf("hevc", "x265", "h265")
    public val AVC_CODECS: Set<String> = setOf("avc", "x264", "h264")
    public val UHD_4K: Set<String> = setOf("4k", "2160p", "uhd")
    public val FHD_1080: Set<String> = setOf("1080p", "1080i", "fhd")

    private val HEVC_ALL: Set<String> = HEVC_CODECS + "265"
    private val AVC_ALL: Set<String> = AVC_CODECS + "264"

    private val BY_TOKEN: Map<String, Set<String>> = buildMap {
        fun addGroup(group: Set<String>) {
            group.forEach { token -> put(token, group - token) }
        }
        addGroup(HEVC_ALL)
        addGroup(AVC_ALL)
        addGroup(UHD_4K)
        addGroup(FHD_1080)
        put("hd", setOf("720p"))
    }

    /** Alternate exact tokens considered equivalent when searching for [token] (never includes [token] itself). */
    public fun alternatesFor(token: String): Set<String> = BY_TOKEN[token].orEmpty()

    /** True when [token] is a codec or resolution qualifier rather than a distinctive title word. */
    public fun isQualifier(token: String): Boolean = token in BY_TOKEN || token == "720p"
}
