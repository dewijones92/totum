package com.dewijones92.totum.pins

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.common.Diag

internal fun BackupService.BackupSettings.withPins(pins: PinStore): BackupService.BackupSettings {
    val settings = this
    return object : BackupService.BackupSettings {
        override fun export(): Map<String, String> = settings.export() + (KEY to PinCodec.encode(pins.pins.value))

        override fun restore(values: Map<String, String>) {
            settings.restore(values)
            val saved = values[KEY]?.let { runCatching { PinCodec.decode(it) }.getOrNull() } ?: return
            val merged = inBackupOrder(saved, pins.pins.value)
            Diag.log("pin", "restored ${saved.size} pin(s) from a backup; ${merged.size} now pinned")
            pins.replaceAll(merged)
        }
    }
}

/**
 * The backup's pins in the backup's order, since somebody arranged them, then the ones only this phone
 * has, which are the newer. A pin in both keeps what this phone knows about it.
 */
internal fun inBackupOrder(saved: List<Pin>, here: List<Pin>): List<Pin> {
    val known = here.associateBy { it.key }
    return (saved.map { known[it.key] ?: it } + here).distinctBy { it.key }
}

internal fun BackupService.BackupSettings.withRecent(recent: RecentActions): BackupService.BackupSettings {
    val settings = this
    return object : BackupService.BackupSettings {
        override fun export(): Map<String, String> =
            settings.export() + (RECENT_KEY to PinCodec.encode(recent.recent.value))

        override fun restore(values: Map<String, String>) {
            settings.restore(values)
            val saved = values[RECENT_KEY]?.let { runCatching { PinCodec.decode(it) }.getOrNull() } ?: return
            recent.mergeMissing(saved)
        }
    }
}

private const val KEY = "pins.v1"
private const val RECENT_KEY = "recent.v1"
