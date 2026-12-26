package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Progress

internal enum class WordShelf(val title: Int) {
    AGAIN(R.string.kids_words_again),
    PRACTISED(R.string.kids_words_practised),
    FOUND(R.string.kids_words_found),
    HEARD(R.string.kids_words_heard),
    TO_COME(R.string.kids_words_to_come),
}

internal fun shelfOf(clip: Clip, progress: Progress): WordShelf {
    val word = progress.word(clip)
    return when {
        progress.practises(clip) -> WordShelf.PRACTISED
        word.again -> WordShelf.AGAIN
        word.firstTries.isNotEmpty() -> WordShelf.FOUND
        word.heard -> WordShelf.HEARD
        else -> WordShelf.TO_COME
    }
}
