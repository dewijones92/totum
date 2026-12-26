package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.dewijones92.totum.tell.Message
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive

/**
 * Work a page starts and must not cut off half-way: it runs in [scope], and says its end itself once the page is
 * left.
 */
@Stable
class WorkThatOutlivesThePage internal constructor(
    val scope: CoroutineScope,
    private val page: CoroutineScope,
    private val tell: (Message) -> Unit,
) {
    fun sayIfThePageIsLeft(words: String, worked: Boolean) {
        if (page.isActive) return
        tell(if (worked) Message.Plain(words, TAG) else Message.Failure(words, TAG))
    }

    private companion object {
        const val TAG = "work"
    }
}

@Composable
fun rememberWorkThatOutlivesThePage(
    outlivesThePage: CoroutineScope?,
    tell: (Message) -> Unit,
): WorkThatOutlivesThePage {
    val page = rememberCoroutineScope()
    val tellNow by rememberUpdatedState(tell)
    return remember(outlivesThePage, page) {
        WorkThatOutlivesThePage(outlivesThePage ?: page, page) { tellNow(it) }
    }
}
