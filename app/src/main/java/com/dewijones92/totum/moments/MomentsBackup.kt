package com.dewijones92.totum.moments

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.withExtra
import com.dewijones92.totum.data.moments.Moments

internal fun BackupService.BackupSettings.withMoments(moments: Moments): BackupService.BackupSettings =
    withExtra(
        key = KEY,
        tag = "moments",
        what = "saved moments",
        read = { moments.encode() },
        apply = { text -> moments.mergeMissing(Moments.decode(text)) },
    )

private const val KEY = "moments.v1"
