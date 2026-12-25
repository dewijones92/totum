package com.dewijones92.totum.ui.common

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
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
    private val sayElsewhere: (String) -> Unit,
) {
    fun sayIfThePageIsLeft(ended: String) {
        if (!page.isActive) sayElsewhere(ended)
    }
}

val asAToast: Context.(String) -> Unit = { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }

@Composable
fun rememberWorkThatOutlivesThePage(
    outlivesThePage: CoroutineScope?,
    tell: Context.(String) -> Unit = asAToast,
): WorkThatOutlivesThePage {
    val page = rememberCoroutineScope()
    val app = LocalContext.current.applicationContext
    return remember(outlivesThePage, page, app) {
        WorkThatOutlivesThePage(outlivesThePage ?: page, page) { app.tell(it) }
    }
}
