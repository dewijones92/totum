package com.dewijones92.totum.cli.serve.filing

object ShowIdentity {
    const val SPLIT_TAG = "totum-split"

    fun subjectOf(name: String, from: String?): String = listOfNotNull(from, name).joinToString(" ")

    fun title(name: String): String = Filing.titleWords(name).joinToString(" ")

    fun displayTitle(name: String): String =
        Filing.titleWords(name).joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

    fun year(name: String): String? = Filing.titleYear(name)

    fun yearsAgree(a: String, b: String): Boolean {
        val first = year(a)
        val second = year(b)
        return first == null || second == null || first == second
    }

    fun sameShow(a: String, b: String): Boolean {
        val wanted = title(a)
        return wanted.isNotEmpty() && wanted == title(b) && yearsAgree(a, b)
    }

    fun folderName(subject: String): String {
        val title = displayTitle(subject)
        val year = year(subject)
        return if (title.isNotEmpty() && year != null) "$title ($year)" else title
    }

    fun isClean(folder: String): Boolean {
        val own = folderName(folder)
        val releaseStyle = ' ' !in folder && ('.' in folder || '_' in folder)
        return own.isNotEmpty() && !releaseStyle && squashed(own) == squashed(folder)
    }

    fun foldersFor(subject: String, topLevel: List<String>): List<String> =
        topLevel.filter { sameShow(subject, it) }.sortedByDescending { isClean(it) }

    fun splitName(clean: String, attempt: Int): String =
        if (attempt <= 1) "$clean [$SPLIT_TAG]" else "$clean [$SPLIT_TAG-$attempt]"
}

private fun squashed(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
