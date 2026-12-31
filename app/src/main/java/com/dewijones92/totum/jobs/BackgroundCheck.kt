package com.dewijones92.totum.jobs

import android.content.Context
import androidx.annotation.StringRes
import com.dewijones92.totum.R

/** The checks that show nothing while they run (ADR 108). Settings say of each what it did last, all in one way. */
enum class BackgroundCheck(val job: String, @get:StringRes val label: Int, val onlyOnWifi: Boolean) {
    NEW_CONTENT("new-content-refresh", R.string.check_new_content, onlyOnWifi = false),
    NEW_UPLOADS("new-uploads", R.string.check_new_uploads, onlyOnWifi = true),
    GROUP_NEWS("group-news", R.string.check_group_news, onlyOnWifi = false),
    SAVED_PICTURES("saved-pictures", R.string.check_saved_pictures, onlyOnWifi = true),
}

/** What a check found, as [LastRun.detail]. */
internal fun foundInWords(new: Int, unread: Int = 0): String =
    (if (new == 0) "nothing new" else "$new new") + if (unread == 0) "" else ", could not be read: $unread"

/** "📥 New uploads: last looked 2 hours ago: 3 new", and why it does not look now, if there is a reason. */
internal fun Context.lastLookLine(check: BackgroundCheck, last: LastRun?, nowMs: Long, metered: Boolean): String {
    val how = when {
        last == null -> getString(R.string.check_never)
        !last.succeeded -> getString(R.string.check_failed, agoText(last.ranAtMs, nowMs), last.detail)
        last.detail.isEmpty() -> getString(R.string.check_looked, agoText(last.ranAtMs, nowMs))
        else -> getString(R.string.check_found, agoText(last.ranAtMs, nowMs), last.detail)
    }
    val waits = if (check.onlyOnWifi && metered) " " + getString(R.string.check_waits_wifi) else ""
    return "${getString(check.label)}: $how$waits"
}
