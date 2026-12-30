package com.dewijones92.totum.data.home

import kotlinx.serialization.Serializable

/** What somebody wrote about a device, on this one. It outranks the name the device sent. */
@Serializable
public data class DeviceMark(val label: String = "", val emoji: String = "", val note: String = "") {
    public val isEmpty: Boolean get() = label.isBlank() && emoji.isBlank() && note.isBlank()

    /** Nothing of it is for a log. */
    override fun toString(): String = "DeviceMark(empty=$isEmpty)"
}

/** What a device is called here: by the label it was given, else as it calls itself. */
public fun DeviceMark?.nameOr(sent: String): String = this?.label.orEmpty().ifBlank { sent }

/** [letters] are the ones of the device's own id in the name it signed in with, or empty where it sent none. */
@Serializable
public data class LabelledDevice(val signIn: String, val letters: String, val mark: DeviceMark)

/**
 * The labels, emojis and notes that somebody gave the devices. They are on this device and in its backup, and are
 * sent nowhere: a note about a device is private, and whatever the home server keeps every device can read (ADR 341).
 *
 * A device that signs in anew has a new id there. Its label finds it again by the letters in its name.
 */
@Serializable
public data class DeviceLabels(val devices: List<LabelledDevice> = emptyList()) {

    public fun of(signIn: String): DeviceMark? = devices.firstOrNull { it.signIn == signIn }?.mark

    /** Every word in them that says something, for the redactor. */
    public val words: Set<String>
        get() = devices.flatMap { listOf(it.mark.label, it.mark.note) }.filter { it.isNotBlank() }.toSet()

    public fun put(device: SignedInDevice, mark: DeviceMark): DeviceLabels {
        val others = devices.filterNot { it.signIn == device.id }
        val short = DeviceMark(
            mark.label.trim().take(LONGEST_LABEL),
            mark.emoji.trim().take(LONGEST_EMOJI),
            mark.note.trim().take(LONGEST_NOTE),
        )
        if (short.isEmpty) return DeviceLabels(others)
        return DeviceLabels((others + LabelledDevice(device.id, lettersIn(device.name), short)).takeLast(MOST))
    }

    /**
     * Moves a label along to the new sign-in of its device. Only one whose own sign-in is gone can move, so two
     * devices with the same letters never take each other's.
     */
    public fun following(signedIn: List<SignedInDevice>): DeviceLabels {
        val here = signedIn.map { it.id }.toSet()
        return signedIn.fold(this) { labels, device ->
            val letters = lettersIn(device.name)
            val lost = labels.devices.lastOrNull { it.letters == letters && it.signIn !in here }
            if (letters.isEmpty() || lost == null || labels.of(device.id) != null) {
                labels
            } else {
                DeviceLabels(labels.devices.map { if (it === lost) it.copy(signIn = device.id) else it })
            }
        }
    }

    /** What is labelled here already stays as it is. */
    public fun withRestored(saved: DeviceLabels): DeviceLabels {
        val missing = saved.devices.filter { old ->
            devices.none { it.signIn == old.signIn || (old.letters.isNotEmpty() && it.letters == old.letters) }
        }
        return DeviceLabels((missing + devices).takeLast(MOST))
    }

    public companion object {
        public const val LONGEST_LABEL: Int = 40
        public const val LONGEST_NOTE: Int = 500
        public const val MOST: Int = 60
        private const val LONGEST_EMOJI = 16
        private val LETTERS = Regex("""\(([A-Za-z0-9]{4})\)$""")

        internal fun lettersIn(name: String): String = LETTERS.find(name.trim())?.groupValues?.get(1).orEmpty()
    }
}
