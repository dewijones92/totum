package com.dewijones92.totum

import android.content.Intent
import android.net.Uri

internal fun Intent.streamAddresses(): List<String> = when (action) {
    Intent.ACTION_SEND ->
        listOfNotNull(getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)).map { it.toString() }
    Intent.ACTION_SEND_MULTIPLE ->
        getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty().map { it.toString() }
    else -> emptyList()
}
