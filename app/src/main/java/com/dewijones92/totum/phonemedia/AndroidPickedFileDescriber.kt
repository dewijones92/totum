package com.dewijones92.totum.phonemedia

import android.content.Context
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.phone.PickedFile
import com.dewijones92.totum.data.phone.SharedFileOffer

interface PickedFileDescribing {
    fun describe(address: String, mimeType: String? = null): PickedFile

    fun describe(offer: SharedFileOffer): PickedFile = describe(offer.uri, offer.mimeType)

    object AsGiven : PickedFileDescribing {
        override fun describe(address: String, mimeType: String?): PickedFile =
            PickedFile(address, address.substringAfterLast('/'), mimeType, null)
    }
}

class AndroidPickedFileDescriber(private val context: Context) : PickedFileDescribing {

    override fun describe(address: String, mimeType: String?): PickedFile {
        val uri = address.toUri()
        var name: String? = null
        var size: Long? = null
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getString(0)
                    size = if (cursor.isNull(1)) null else cursor.getLong(1)
                }
            }
        }.onFailure { Diag.warn("phone-media", "could not read a picked file's name and size", it) }
        val type = mimeType ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()
        return PickedFile(address, name ?: uri.lastPathSegment, type, size)
    }
}
