package com.dewijones92.totum.update

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.io.IOException

internal fun installedApkOf(context: Context, packageName: String): File = try {
    File(context.packageManager.getApplicationInfo(packageName, 0).sourceDir)
} catch (e: PackageManager.NameNotFoundException) {
    throw IOException("$packageName is not installed", e)
}
