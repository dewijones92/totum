package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.HttpRequest

public data class Sender(public val address: String, public val name: String)

public interface SenderMemory {
    public val wanted: Boolean

    public fun allowed(): List<Sender>

    public fun allow(sender: Sender)

    public fun forget(address: String)
}

public object NobodyElse : SenderMemory {
    override val wanted: Boolean get() = false

    override fun allowed(): List<Sender> = emptyList()

    override fun allow(sender: Sender): Unit = Unit

    override fun forget(address: String): Unit = Unit
}

internal fun senderOf(request: HttpRequest): Sender {
    val agent = request.header("user-agent").orEmpty()
    val said = request.header("friendlyname.dlna.org")
        ?: ANDROID_MODEL.find(agent)?.groupValues?.get(1)
        ?: agent.split(' ', ',', ';', '(', ')')
            .map { it.substringBefore('/').trim() }
            .firstOrNull { it.length > 1 && it.any(Char::isLetter) && it.lowercase() !in SAYS_NOTHING }
    val name = said?.filterNot(Char::isISOControl)?.trim()?.take(NAME_CHARS).orEmpty()
    return Sender(request.from, name.ifEmpty { "A device" })
}

private val ANDROID_MODEL = Regex("""Android [^;)]+; ([^;)]+?) Build/""")
private const val NAME_CHARS = 40
private val SAYS_NOTHING = setOf(
    "linux", "android", "windows", "microsoft-windows", "darwin", "cfnetwork", "ios", "macos", "upnp", "dlna",
    "dlnadoc", "java", "dalvik", "okhttp", "mozilla", "python", "python-urllib", "compatible", "nt", "sdk", "portable",
)
