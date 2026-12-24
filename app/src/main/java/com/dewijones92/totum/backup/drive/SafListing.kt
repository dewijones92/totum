package com.dewijones92.totum.backup.drive

import java.io.IOException

data class SafRow(val documentId: String, val copy: BackupCopy)

data class SafListing(val rows: List<SafRow>, val stillLoading: Boolean = false, val error: String? = null) {
    val incomplete: String?
        get() = when {
            error != null -> error
            stillLoading -> "it is still loading"
            else -> null
        }

    fun some(): List<SafRow> = if (rows.isEmpty()) whole() else rows

    fun whole(): List<SafRow> {
        incomplete?.let { throw IOException("the folder could not be read: $it") }
        return rows
    }

    fun idOf(name: String): String? {
        val found = rows.firstOrNull { it.copy.name == name }
        if (found == null) incomplete?.let { throw IOException("could not look for $name: $it") }
        return found?.documentId
    }

    companion object {
        val NO_ANSWER = SafListing(emptyList(), error = "the app that holds it gave no answer")
    }
}
