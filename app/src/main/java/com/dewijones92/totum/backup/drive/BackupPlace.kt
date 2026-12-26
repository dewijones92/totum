package com.dewijones92.totum.backup.drive

import com.dewijones92.totum.common.DeviceWord
import java.net.URLDecoder

data class BackupPlace(val kind: Kind, val provider: String, val words: String) {
    enum class Kind { DRIVE, PHONE, REMOVABLE, OTHER_APP }

    val onlyOnThisPhone: Boolean get() = kind == Kind.PHONE

    val logged: String get() = "${kind.name.lowercase()} [$provider]"

    companion object {
        private const val PHONE_STORAGE = "com.android.externalstorage.documents"
        private val DRIVE = setOf("com.google.android.apps.docs.storage", "com.google.android.apps.docs.storage.legacy")
        private val PHONE_LISTS = setOf(
            "com.android.providers.downloads.documents",
            "com.android.providers.media.documents",
        )
        private val PHONE_VOLUMES = setOf("primary", "home")
        private val ADDRESS = Regex("""content://([^/\s]+)\S*""")

        fun of(location: BackupLocation): BackupPlace {
            val provider = location.uri.substringAfter("://").substringBefore('/')
            val thing = if (location.isFolder) "folder" else "file"
            val storagePath = decoded(location.uri.substringAfterLast('/'))
            return when (provider) {
                in DRIVE -> BackupPlace(Kind.DRIVE, provider, "a $thing on Google Drive")
                in PHONE_LISTS -> BackupPlace(Kind.PHONE, provider, "a $thing on ${DeviceWord.thisDevice}")
                PHONE_STORAGE -> onStorage(provider, thing, storagePath)
                else -> BackupPlace(Kind.OTHER_APP, provider, "a $thing in another app ($provider)")
            }
        }

        fun withoutAddresses(text: String): String = ADDRESS.replace(text) { "[an address of ${it.groupValues[1]}]" }

        private fun onStorage(provider: String, thing: String, storagePath: String): BackupPlace {
            if (storagePath.substringBefore(':') !in PHONE_VOLUMES) {
                return BackupPlace(Kind.REMOVABLE, provider, "a $thing on a memory card or USB drive")
            }
            val path = storagePath.substringAfter(':')
            val what = if (path.isBlank()) "a $thing" else "the $thing $path"
            return BackupPlace(Kind.PHONE, provider, "$what on ${DeviceWord.thisDevice}")
        }

        private fun decoded(segment: String): String =
            runCatching { URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrDefault(segment)
    }
}
