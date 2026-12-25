package com.dewijones92.totum.notifications

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.downloads.home.tellCutOff

internal fun endWhatTheLastRunLeftGoing(context: Context, startedAtMs: Long) {
    val manager = NotificationManagerCompat.from(context)
    val leftOver = runCatching {
        manager.activeNotifications.map { PostedNotice(it) }.filter { it.isLeftOver(startedAtMs) }
    }.getOrElse {
        Diag.warn("notices", "dewidebug could not look for progress notices the last run left behind", it)
        return
    }
    leftOver.forEach { notice ->
        val copy = notice.copyBeingSent
        if (copy != null) tellCutOff(context, copy) else manager.cancel(notice.tag, notice.id)
    }
    Diag.log(
        "notices",
        "dewidebug the last run left ${leftOver.size} progress notice(s) that nothing was moving any more " +
            "[ids=${leftOver.map { it.id }}, copies to the Pi cut off=${leftOver.count { it.copyBeingSent != null }}]",
    )
}
