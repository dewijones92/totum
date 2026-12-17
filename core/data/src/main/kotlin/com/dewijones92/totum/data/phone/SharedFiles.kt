package com.dewijones92.totum.data.phone

public data class SharedFileOffer(public val uri: String, public val mimeType: String?)

public object SharedFiles {
    private const val VIEW = "android.intent.action.VIEW"
    private const val SEND = "android.intent.action.SEND"
    private const val SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE"
    private val FILE_SCHEMES = listOf("content://", "file://")

    public fun offers(action: String?, type: String?, data: String?, streams: List<String>): List<SharedFileOffer> {
        val addresses = when (action) {
            VIEW -> listOfNotNull(data)
            SEND -> streams.take(1)
            SEND_MULTIPLE -> streams
            else -> emptyList()
        }
        if (addresses.isEmpty() || !typeMayBeMedia(type)) return emptyList()
        val own = type?.takeUnless { it.endsWith("/*") }
        return addresses
            .filter { address -> FILE_SCHEMES.any { address.startsWith(it) } }
            .distinct()
            .map { SharedFileOffer(it, own) }
    }

    public fun describe(action: String?, type: String?, data: String?, streams: List<String>, offered: Int): String =
        "action=${action?.substringAfterLast('.')} type=$type hasData=${data != null} " +
            "streams=${streams.size} offered=$offered"

    private fun typeMayBeMedia(type: String?): Boolean =
        type == null || PickedKinds.of(type, displayName = null) != null
}
