package com.dewijones92.totum.clock

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag

enum class EndSoundTrouble(@param:StringRes val words: Int) {
    NO_VOLUME(R.string.clock_trouble_volume),
    DO_NOT_DISTURB(R.string.clock_trouble_disturb),
    NO_NOTIFICATIONS(R.string.clock_trouble_notifications),
}

internal data class EndSoundInputs(
    val alarmVolume: Int,
    val filter: Int,
    val alarmsMayPass: Boolean,
    val notifies: Boolean,
)

internal fun endSoundTrouble(inputs: EndSoundInputs): EndSoundTrouble? = when {
    inputs.alarmVolume == 0 -> EndSoundTrouble.NO_VOLUME
    inputs.filter == NotificationManager.INTERRUPTION_FILTER_NONE -> EndSoundTrouble.DO_NOT_DISTURB
    inputs.filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY && !inputs.alarmsMayPass ->
        EndSoundTrouble.DO_NOT_DISTURB
    !inputs.notifies -> EndSoundTrouble.NO_NOTIFICATIONS
    else -> null
}

internal fun endSoundTrouble(context: Context): EndSoundTrouble? {
    val manager = context.getSystemService(NotificationManager::class.java)
    val inputs = EndSoundInputs(
        alarmVolume = context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM),
        filter = manager.currentInterruptionFilter,
        alarmsMayPass = runCatching {
            manager.consolidatedNotificationPolicy.priorityCategories and
                NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0
        }.getOrElse {
            Diag.log(ClockController.TAG, "dewidebug clock cannot read what Do not disturb lets through: $it")
            true
        },
        notifies = manager.areNotificationsEnabled(),
    )
    return endSoundTrouble(inputs).also {
        Diag.log(ClockController.TAG, "dewidebug clock end sound: $inputs -> ${it ?: "will be heard"}")
    }
}
