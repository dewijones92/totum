package com.dewijones92.totum.homeserver

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.withExtra
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.DeviceLabels
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The labels as text. What cannot be read is never quoted: the reason would hold a part of it. */
internal object DeviceLabelsBackup {
    /** `AskStateSource` takes this out again: a state can go to the home server, and the labels must not. */
    const val KEY = "device-labels.v1"

    private val json = Json { ignoreUnknownKeys = true }

    fun encoded(labels: DeviceLabels): String = json.encodeToString(DeviceLabels.serializer(), labels)

    fun decoded(text: String): DeviceLabels? = try {
        json.decodeFromString(DeviceLabels.serializer(), text)
    } catch (failure: SerializationException) {
        Diag.warn("devices", "dewidebug the labels of the devices cannot be read (${failure.javaClass.simpleName})")
        null
    }
}

internal fun BackupService.BackupSettings.withDeviceLabels(store: DeviceLabelStore): BackupService.BackupSettings =
    withExtra(
        key = DeviceLabelsBackup.KEY,
        tag = "devices",
        what = "the labels of the devices",
        read = { store.labels.value.takeIf { it.devices.isNotEmpty() }?.let(DeviceLabelsBackup::encoded) },
        apply = { text ->
            val saved = requireNotNull(DeviceLabelsBackup.decoded(text)) { "no labels" }
            store.change { it.withRestored(saved) }
        },
    )
