package com.dewijones92.totum.playback

import android.content.Context
import android.os.Environment
import java.io.File

public object PhoneFolders {
    public fun downloads(context: Context): File = File(context.filesDir, "downloads")

    public fun googlePhotos(context: Context): File = File(context.filesDir, "google-photos")

    public fun screenPictures(context: Context): File = File(context.cacheDir, "screen-pictures")

    public fun sharedFrom(context: Context): List<File> = listOf(
        Environment.getStorageDirectory(),
        downloads(context),
        googlePhotos(context),
        screenPictures(context),
    )
}
