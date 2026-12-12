package com.dewijones92.totum.data.subscription

import com.dewijones92.totum.data.net.FeedValidators
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaItemId

/**
 * What a feed's last full read left behind so the next refresh can be cheap: the server's validators for
 * the feed document, the parser generation that read it, and the chapter file each episode's chapters
 * came from. [generation] is how a better parser invalidates validators: a feed read by an older parser
 * is fetched in full once, rather than answered "not modified" and kept with its old reading.
 */
public data class FeedSync(
    val validators: FeedValidators = FeedValidators.NONE,
    val generation: Int? = null,
    val chapterUrls: Map<MediaItemId, String> = emptyMap(),
) {
    public companion object {
        public val NONE: FeedSync = FeedSync()
    }
}

public data class KnownChapters(val url: String, val chapters: List<Chapter>)
