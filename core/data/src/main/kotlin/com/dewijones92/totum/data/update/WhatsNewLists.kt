package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

public sealed interface NewsLookup {
    public data class Found(val list: NewsList) : NewsLookup

    /** [forGood] when the release has no list this app can read, so asking again would not help. */
    public data class Unavailable(val detail: String, val forGood: Boolean) : NewsLookup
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
            is FetchResult.Failure -> NewsLookup.Unavailable(fetched.detail, fetched.httpStatus == NOT_FOUND)
            is FetchResult.Success -> withContext(io) {
                val list = newsListFrom(fetched.body)
                    ?: return@withContext NewsLookup.Unavailable("unreadable list", forGood = true)
                keep(fetched.body)
                NewsLookup.Found(list)
            }
        }
    }

    public suspend fun kept(): NewsList? = withContext(io) {
        try {
            if (file.exists()) newsListFrom(file.readText()) else null
        } catch (_: IOException) {
            null
        }
    }

    private fun keep(text: String) {
        runCatching { file.writeTextReplacing(text) }
            .onFailure { Diag.warn(TAG, "the list of what is new could not be kept: $it") }
    }

    private companion object {
        const val TAG = "whatsnew"
        const val NOT_FOUND = 404
        const val LIST_NAME = "whats-new.json"
    }
}
