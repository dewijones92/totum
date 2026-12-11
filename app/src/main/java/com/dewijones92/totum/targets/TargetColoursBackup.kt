package com.dewijones92.totum.targets

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.withExtra
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

internal fun BackupService.BackupSettings.withTargetColours(
    targets: () -> TargetsRepository,
): BackupService.BackupSettings = withTargetColoursOf(
    read = { targets().colourChoices.value },
    apply = { chosen -> targets().restoreColourChoices(chosen) },
)

internal fun BackupService.BackupSettings.withTargetColoursOf(
    read: () -> Map<String, Long>,
    apply: (Map<String, Long>) -> Unit,
): BackupService.BackupSettings = withExtra(
    key = BACKUP_KEY,
    tag = "targets",
    what = "the colours chosen for devices",
    read = { read().takeIf { it.isNotEmpty() }?.let { Json.encodeToString(serializer, it) } },
    apply = { text -> apply(Json.decodeFromString(serializer, text)) },
)

private const val BACKUP_KEY = "target-colours.v1"
private val serializer = MapSerializer(String.serializer(), Long.serializer())
