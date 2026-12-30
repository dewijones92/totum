package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.home.DeviceBook
import com.dewijones92.totum.data.home.DeviceLabels
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.data.home.nameOr

/** [id] is the one a device made itself. It outlives a sign-in, and so does [name], the last name it had. */
public data class FamilyId(val id: String, val name: String) {
    override fun toString(): String = "FamilyId($id)"
}

/** The other side of an agreement: a device this phone controls, or the phone that controls this device. */
public data class Adopted(
    val id: String,
    val name: String,
    val secret: String,
    /** The last sign-in it was seen with. A new one ends nothing. */
    val signIn: String? = null,
    val missingSinceMs: Long? = null,
) {
    override fun toString(): String = "Adopted($id, signIn=$signIn, missingSince=$missingSinceMs)"
}

/** Its name on this device, the same one as on its page in My devices. */
public fun DeviceLabels.nameOf(device: Adopted): String = device.signIn?.let { of(it) }.nameOr(device.name)

public interface AdoptedMemory {
    public fun all(): List<Adopted>

    /** In the place of the one with the same id. */
    public fun keep(adopted: Adopted)

    public fun forget(id: String)
}

public class AdoptedInMemory(first: List<Adopted> = emptyList()) : AdoptedMemory {
    private val kept = LinkedHashMap(first.associateBy { it.id })

    @Synchronized
    override fun all(): List<Adopted> = kept.values.toList()

    @Synchronized
    override fun keep(adopted: Adopted) {
        kept[adopted.id] = adopted
    }

    @Synchronized
    override fun forget(id: String) {
        kept.remove(id)
    }
}

public sealed interface StillThere {
    /** With what is known of it now. */
    public data class Yes(val adopted: Adopted) : StillThere

    public data object Gone : StillThere

    /** What was read says nothing about it. */
    public data object NotKnown : StillThere
}

/**
 * Whether the other side of an agreement is still signed in. Only lists that were really read, that are whole enough to
 * hold this device itself, and that say the same an hour later, can end an agreement.
 */
public fun Adopted.stillThere(
    me: String,
    signedIn: HomeAnswer<List<SignedInDevice>>,
    book: HomeAnswer<DeviceBook>,
    nowMs: Long,
): StillThere {
    val devices = (signedIn as? HomeAnswer.Ok)?.value ?: return StillThere.NotKnown
    val known = (book as? HomeAnswer.Ok)?.value?.devices ?: return StillThere.NotKnown
    if (devices.none { it.isThisOne } || known.none { it.own == me }) return StillThere.NotKnown
    val here = devices.mapTo(HashSet()) { it.id }
    val signedInAs = known.firstOrNull { it.own == id && it.signIn in here }?.signIn ?: signIn?.takeIf { it in here }
    return when {
        signedInAs != null -> StillThere.Yes(copy(signIn = signedInAs, missingSinceMs = null))
        missingSinceMs == null || nowMs < missingSinceMs -> StillThere.Yes(copy(missingSinceMs = nowMs))
        nowMs - missingSinceMs < MISSING_FOR_MS -> StillThere.Yes(this)
        else -> StillThere.Gone
    }
}

private const val MISSING_FOR_MS = 3_600_000L
