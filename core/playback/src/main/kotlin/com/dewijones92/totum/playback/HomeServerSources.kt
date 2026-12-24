package com.dewijones92.totum.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.SavedPictureFiles

@UnstableApi
internal fun homeServerAware(upstream: DataSource.Factory): DataSource.Factory =
    ResolvingDataSource.Factory(upstream) { spec ->
        val headers = HomeServerAuth.headersFor(spec.uri.host)
        if (headers.isEmpty()) spec else spec.withAdditionalHeaders(headers)
    }

@UnstableApi
internal fun savedPictureFirst(upstream: DataSource.Factory): DataSource.Factory =
    ResolvingDataSource.Factory(upstream) { spec ->
        SavedPictureFiles.fileFor(spec.uri.toString())?.let { spec.withUri(Uri.fromFile(it)) } ?: spec
    }
