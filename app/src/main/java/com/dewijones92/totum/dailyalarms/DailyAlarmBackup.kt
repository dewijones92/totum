package com.dewijones92.totum.dailyalarms

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.withExtra
import com.dewijones92.totum.common.Diag
import java.time.LocalDate

private val readyMade = listOf(DailyAlarm(id = DailyAlarmController.PICKUP_ID), DailyAlarm.FRIDGE)

/** A restore takes no alarm away from a phone in use (ADR 53). */
internal fun mergedAlarms(phone: List<DailyAlarm>, saved: List<DailyAlarm>, today: LocalDate): List<DailyAlarm> {
    val kept = phone.map { mine ->
        val theirs = saved.firstOrNull { it.id == mine.id }
        if (theirs != null && mine in readyMade) theirs else mine
    }
    val added = saved.filter { alarm ->
        phone.none { it.id == alarm.id } && alarm.once?.isBefore(today) != true
    }
    return kept + added
}

/** On a new phone, the ready-made alarms the backup shows were deleted; one that is on goes only for an empty list. */
internal fun withoutTheDeleted(phone: List<DailyAlarm>, saved: List<DailyAlarm>): List<DailyAlarm> =
    phone.filterNot { mine ->
        mine in readyMade && saved.none { it.id == mine.id } && (saved.isEmpty() || !mine.enabled)
    }

/** An alarm that was deleted is a sign of use too. */
internal fun DailyAlarmController.hasOnlyUntouchedReadyMade(): Boolean =
    view.value.alarms.toSet() == readyMade.toSet()

internal fun DailyAlarmController.restoredOnANewPhone(settings: Map<String, String>) {
    val saved = settings[KEY]?.let { runCatching { AlarmCodec.decodeAlarms(it) }.getOrNull() }
    Diag.log(DailyAlarmController.TAG, "dewidebug restored on a new phone: the backup has ${saved?.size} alarm(s)")
    if (saved != null) update("backup restore on a new phone") { withoutTheDeleted(it, saved) }
}

internal fun BackupService.BackupSettings.withDailyAlarms(alarms: DailyAlarmController): BackupService.BackupSettings =
    withExtra(
        key = KEY,
        tag = DailyAlarmController.TAG,
        what = "daily alarms",
        read = { AlarmCodec.encodeAlarms(alarms.view.value.alarms) },
        apply = { text ->
            val saved = AlarmCodec.decodeAlarms(text)
            alarms.update("backup restore") { phone -> mergedAlarms(phone, saved, LocalDate.now()) }
        },
    )

private const val KEY = "dailyalarms.v1"
