package com.dewijones92.totum.data.home

import kotlinx.serialization.Serializable

/**
 * What a device says about itself. What it cannot tell is left out. Every signed-in device can read this, so it holds
 * nothing that is played, no place finer than a country, and no address that the internet can see (ADR 341).
 */
@Serializable
public data class DeviceFacts(
    /** One of [PHONE], [TABLET] and [TV], or a word of a later version. */
    val kind: String = "",
    val model: String = "",
    val android: String = "",
    val totum: String = "",
    val battery: Int? = null,
    val charging: Boolean? = null,
    val freeBytes: Long? = null,
    /** One of [WIFI] and [MOBILE], or a word of a later version. */
    val network: String = "",
    val homeAddress: String = "",
    val timeZone: String = "",
    /** Two letters: the country of the mobile network it is on. */
    val country: String = "",
    /** How many items wait in its queue. */
    val waiting: Int? = null,
    /** The TV or speaker it plays on, or empty when it is itself. People name those after rooms and persons. */
    val playsOn: String = "",
) {
    /** Nothing of it is for a log: it holds an address, a place and a name. */
    override fun toString(): String = "DeviceFacts($kind, Totum $totum)"

    public companion object {
        public const val PHONE: String = "PHONE"
        public const val TABLET: String = "TABLET"
        public const val TV: String = "TV"
        public const val WIFI: String = "WIFI"
        public const val MOBILE: String = "MOBILE"
    }
}

/** The facts of the device with the sign-in [signIn]. [own] is an id it made itself, which outlives a sign-in. */
@Serializable
public data class DeviceTold(val signIn: String, val own: String, val facts: DeviceFacts)

/** [signedIn] is who the sign-in service says is signed in. Of anybody else nothing is kept. */
@Serializable
public data class DevicesAsk(val signedIn: List<String>)

@Serializable
public data class DeviceGone(val signIn: String)

/** What [signIn] told last, all of it at [toldAtMs]. */
@Serializable
public data class KnownDevice(val signIn: String, val own: String = "", val facts: DeviceFacts, val toldAtMs: Long)

/**
 * What the home server knows about the signed-in devices. It is no list of who is signed in: that is the sign-in
 * service's alone (ADR 90). Only the last word of each device is kept, so there is no history of places.
 */
@Serializable
public data class DeviceBook(val devices: List<KnownDevice> = emptyList()) {

    public fun hear(told: DeviceTold, nowMs: Long): DeviceBook {
        val own = told.own.short()
        val signIn = told.signIn.short()
        if (signIn.isBlank()) return this
        val others = devices.filterNot { it.signIn == signIn || (own.isNotBlank() && it.own == own) }
        val all = others + KnownDevice(signIn, own, told.facts.short(), nowMs)
        return copy(devices = all.sortedBy { it.toldAtMs }.takeLast(MOST))
    }

    public fun forget(signIn: String): DeviceBook = copy(devices = devices.filterNot { it.signIn == signIn })

    /**
     * Lets go of what is about nobody who is signed in. One heard of within a day stays, because it may have signed in
     * after the list was read. An empty list says nothing: whoever asks is signed in, so it cannot be right.
     */
    public fun onlyOf(signedIn: List<String>, nowMs: Long): DeviceBook {
        if (signedIn.isEmpty()) return this
        val here = signedIn.toSet()
        val kept = devices.filter { it.signIn in here || nowMs - it.toldAtMs < FRESH_MS }
        return if (kept.size == devices.size) this else copy(devices = kept)
    }

    public companion object {
        /** The sign-in service has 20 devices at most, and TVs besides. */
        public const val MOST: Int = 40
        private const val LONGEST = 80
        private const val FRESH_MS = 86_400_000L

        private fun String.short(): String = trim().take(LONGEST)

        private fun DeviceFacts.short() = copy(
            kind = kind.short(),
            model = model.short(),
            android = android.short(),
            totum = totum.short(),
            network = network.short(),
            homeAddress = homeAddress.short(),
            timeZone = timeZone.short(),
            country = country.short(),
            playsOn = playsOn.short(),
        )
    }
}
