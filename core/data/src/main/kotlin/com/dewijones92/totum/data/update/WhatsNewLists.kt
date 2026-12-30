package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

public sealed interface NewsLookup {
    public data class Found(val changes: List<NewChange>) : NewsLookup
    public data class Unavailable(val detail: String) : NewsLookup
}

/** The list of what is new that a release carries. The last one is kept in [file] for when there is no network. */
public class WhatsNewLists(
    private val fetcher: HttpTextFetcher,
    private val file: File,
    private val repository: String = TOTUM_REPOSITORY,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** A file of the release, and not one of the 60 asks an hour that GitHub counts. */
    public suspend fun of(version: AppVersion): NewsLookup {
        val url = HttpUrl.of("https://github.com/$repository/releases/download/v$version/$LIST_NAME")
        return when (val fetched = fetcher.fetch(url)) {
            is FetchResult.Failure -> NewsLookup.Unavailable(fetched.detail)
            is FetchResult.Success -> {
                val changes = newChangesFrom(fetched.body) ?: return NewsLookup.Unavailable("unreadable list")
                keep(fetched.body)
                NewsLookup.Found(changes)
            }
        }
    }

    public suspend fun kept(): List<NewChange>? = withContext(io) {
        try {
            if (file.exists()) newChangesFrom(file.readText()) else null
        } catch (_: IOException) {
            null
        }
    }

    private suspend fun keep(text: String) = withContext(io) {
        val beside = File(file.path + ".new")
        try {
            file.parentFile?.mkdirs()
            beside.writeText(text)
            if (!beside.renameTo(file)) beside.delete()
        } catch (_: IOException) {
            beside.delete()
        }
    }

    private companion object {
        const val LIST_NAME = "whats-new.json"
    }
}
