package com.dewijones92.totum.doors

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.dewijones92.totum.clock.TimerLengths
import com.dewijones92.totum.clock.TimerNews
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.reminders.kit.JsonPrefs
import kotlinx.serialization.json.Json

class AndroidDoorPorts(private val context: Context) : DoorPorts {
    private val prefs = JsonPrefs(context, "totum_doors", DoorKeeper.TAG)

    override fun load(): DoorChoices =
        prefs.read(KEY, DoorChoices()) { json.decodeFromString(DoorChoices.serializer(), it) }

    override fun save(choices: DoorChoices) =
        prefs.write(KEY, json.encodeToString(DoorChoices.serializer(), choices))

    override fun set(entrance: Entrance, open: Boolean) {
        val wanted = if (open) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        val words = "the entrance $entrance is to be ${if (open) "open" else "shut"} for Android"
        val entry = entrance.on(context)
        runCatching {
            if (context.packageManager.getComponentEnabledSetting(entry) == wanted) return
            context.packageManager.setComponentEnabledSetting(entry, wanted, PackageManager.DONT_KILL_APP)
        }
            .onSuccess { Diag.log(DoorKeeper.TAG, "dewidebug $words: done") }
            .onFailure { Diag.warn(DoorKeeper.TAG, "dewidebug $words: Android refused", it) }
    }

    override fun announce(news: TimerNews) {
        val said = if (news.started) TIMER_STARTED else TIMER_ENDED
        Diag.log(DoorKeeper.TAG, "dewidebug told the other apps: $said, ${news.lengthMs}ms, early=${news.early}")
        context.sendBroadcast(
            Intent(said)
                .putExtra(SECONDS, (news.lengthMs / TimerLengths.SECOND_MS).toInt())
                .putExtra(EARLY, news.early),
        )
    }

    companion object {
        const val TIMER_STARTED = "com.dewijones92.totum.event.TIMER_STARTED"
        const val TIMER_ENDED = "com.dewijones92.totum.event.TIMER_ENDED"
        const val SECONDS = "seconds"
        const val EARLY = "early"
        private const val KEY = "choices"
        private val json = Json { ignoreUnknownKeys = true }
    }
}

internal fun Entrance.on(context: Context) =
    ComponentName(context, "${AndroidDoorPorts::class.java.packageName}.$entry")
