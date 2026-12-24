package com.dewijones92.totum.domain

public enum class CopyPlace { PHONE, PI }

public enum class CopyForm { SOUND, VIDEO, PICTURE, FILES }

public data class KeptCopy(
    public val place: CopyPlace,
    public val form: CopyForm,
    public val height: Int? = null,
    public val bytes: Long? = null,
)

/** What the home server has said about one item, last time it said anything. */
public sealed interface PiSays {
    public data object NoPi : PiSays

    /** The first answer of this run is on its way, and nothing is remembered from before. */
    public data object Asking : PiSays

    public data object NotHeard : PiSays

    public data object HasNothing : PiSays

    public data object OnItsWay : PiSays

    public data class HasIt(val form: CopyForm, val height: Int? = null, val bytes: Long? = null) : PiSays
}

/** The one answer to "where is this kept?". There is always an answer, and not knowing is one of them. */
public sealed interface KeptWhere {
    public data class Here(val copies: List<KeptCopy>) : KeptWhere {
        init {
            require(copies.isNotEmpty()) { "kept here needs a copy" }
        }
    }

    public data object OnItsWay : KeptWhere

    public data object NotSaved : KeptWhere

    public data object NeverSaved : KeptWhere

    /** The Pi is being asked. A moment's silence, never a claim. */
    public data object Asking : KeptWhere

    public data object NotKnown : KeptWhere
}

public fun keptWhere(
    id: MediaItemId,
    phone: DownloadState,
    phoneBytes: Long?,
    pi: PiSays,
    opensElsewhere: Boolean = false,
): KeptWhere {
    val copies = listOfNotNull(phoneCopy(id, phone, phoneBytes), piCopy(id, pi))
    return when {
        copies.isNotEmpty() -> KeptWhere.Here(copies)
        phone is DownloadState.Downloading || pi == PiSays.OnItsWay -> KeptWhere.OnItsWay
        opensElsewhere -> KeptWhere.NeverSaved
        pi == PiSays.Asking -> KeptWhere.Asking
        pi == PiSays.NotHeard -> KeptWhere.NotKnown
        phone is DownloadState.Failed && phone.isPermanent -> KeptWhere.NeverSaved
        else -> KeptWhere.NotSaved
    }
}

private fun phoneCopy(id: MediaItemId, phone: DownloadState, bytes: Long?): KeptCopy? {
    if (phone is DownloadState.Downloaded) {
        val form = if (phone.audioOnly) CopyForm.SOUND else CopyForm.VIDEO
        return KeptCopy(CopyPlace.PHONE, form, phone.height.takeUnless { phone.audioOnly }, bytes)
    }
    val (kind, _) = PhoneMediaIds.parse(id.value) ?: return null
    return KeptCopy(CopyPlace.PHONE, kind.form, height = null, bytes = bytes)
}

private fun piCopy(id: MediaItemId, pi: PiSays): KeptCopy? = when {
    pi is PiSays.HasIt -> KeptCopy(CopyPlace.PI, pi.form, pi.height.takeIf { pi.form == CopyForm.VIDEO }, pi.bytes)
    id.value.startsWith(JellyfinIds.PREFIX) -> KeptCopy(CopyPlace.PI, CopyForm.VIDEO)
    else -> null
}

private val PhoneMediaKind.form: CopyForm
    get() = when (this) {
        PhoneMediaKind.VIDEO -> CopyForm.VIDEO
        PhoneMediaKind.AUDIO -> CopyForm.SOUND
        PhoneMediaKind.PHOTO -> CopyForm.PICTURE
    }
