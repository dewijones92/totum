package com.dewijones92.totum.data.spoiler

/**
 * "Tollan, final" says that Tollan got there. So a stage (a final, a round) stays in a title only where both sides are
 * named, and not even there when the real title says that somebody reached it (ADR 141).
 */
internal object WhoGotThere {

    /** Somebody reached a stage: "books a place in the final", "Tollan's speech after the final". */
    fun isTold(title: String): Boolean = GOT_THERE.any { it.containsMatchIn(title) }

    /** [title] without the stages that give somebody away, by what [original] says when it is known. */
    fun hidden(title: String, original: String = title): String {
        val bothSides = SIDES.containsMatchIn(title)
        val reached = if (bothSides) reachedIn(original) else emptySet()
        val kept = STAGE_WITH_ITS_JOIN.replace(title) { found ->
            if (bothSides && nameOf(found.groupValues[1]) !in reached) found.value else ""
        }
        return if (kept == title) title else kept.trim { it.isWhitespace() || it in JOINS }
    }

    /** Those that are named only as the place that somebody got to, and not as what is played here. */
    private fun reachedIn(original: String): Set<String> {
        val gotTo = GOT_THERE.flatMap { it.findAll(original) }.map { nameOf(it.groupValues[1]) }
        val named = STAGE_WITH_ITS_JOIN.findAll(original).map { nameOf(it.groupValues[1]) }.toList()
        return gotTo.filter { stage -> named.count { it == stage } <= gotTo.count { it == stage } }.toSet()
    }

    private fun nameOf(stage: String): String =
        stage.lowercase().filter { it.isLetterOrDigit() }.removeSuffix("s").removeSuffix("final")

    private const val JOINS = "-–—|,:(["
    private const val NOT_A_MATCH =
        """chapter|fantasy|cut|thoughts?|words?|episode|season|boss|day|week|hour|minutes?|version|call|part|lap|""" +
            """stretch|hurdle|answer|step|touch(?:es)?|report|exams?|year|goodbye|farewell|destination|frontier"""
    private const val A_STRETCH =
        """seconds?|minutes?|mins?|hours?|days?|weeks?|months?|years?|seasons?|episodes?|laps?|games|miles?|times"""
    private const val STAGE =
        """(?:semi|quarter)[- ]?finals?|(?<!\b(?:ATP|WTA) )finals?(?!\s+(?:$NOT_A_MATCH)\b)|""" +
            """semis?(?!-?\s?[a-z])|quarters|""" +
            """last[- ](?:4|8|16|32|64|128|four|eight|sixteen)(?!\s+(?:$A_STRETCH)\b)|""" +
            """round of \d+|r(?:16|32|64|128)|qf|sf|""" +
            """(?:first|second|third|fourth|fifth|1st|2nd|3rd|4th|5th) round|round \d+"""
    private const val WHOSE = """(?:the|a|an|his|her|their)"""
    private val SIDES = Regex("""[\p{L}\d][.)]?\s+(?:v|vs|VS|Vs|versus)\.?\s+\p{L}""")
    private val STAGE_WITH_ITS_JOIN = Regex(
        """[\s\-–—|,:(\[]*(?:\b(?:after|before|in|into|at|to|of|for|from)\s+)?(?:\b$WHOSE\s+)?\b($STAGE)\b[)\]]?""",
        RegexOption.IGNORE_CASE,
    )
    private val GOT_THERE = listOf(
        """\b(?:reach(?:es|ed|ing)?|books?|booked|seals?|sealed|secures?|secured|storms?|stormed|cruises?|cruised|""" +
            """march(?:es|ed)?|progress(?:es|ed)?|qualif(?:y|ies|ied)|through|into)\b""" +
            """(?:\s+[\p{L}\d'’-]+){0,5}?\s+($STAGE)\b""",
        """\b(?:makes?|made)(?:\s+(?:it|to|through|$WHOSE|first|second|third|another|straight)){1,5}\s+($STAGE)\b""",
        """\p{L}['’]s\b[^|:]{0,40}\s(?:after|before|in|to)\s+$WHOSE\s+($STAGE)\b""",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
}
