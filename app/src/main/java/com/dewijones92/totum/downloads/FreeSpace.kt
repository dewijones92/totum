package com.dewijones92.totum.downloads

import android.content.Context
import android.os.StatFs

internal fun freeSpaceForDownloads(context: Context): Long? =
    runCatching { StatFs(context.filesDir.path).availableBytes }.getOrNull()
