package com.dewijones92.totum.common

import java.io.File
import java.time.Instant

public object FirstUses {

    public enum class Feature(public val label: String) {
        THROTTLE_ROUTE_CHANGED("throttle rescue: another route chosen for a held-back stream"),
        THROTTLE_GAVE_UP("throttle rescue: every route held back, the item given up for now"),
        STALL_BLAMED_ON_THE_SERVER("a stall the server caused not counted against the link"),
        CHANNEL_CHOOSER_ASKED("a collaboration asked which channel"),
        CHANNEL_SUBSCRIPTION_FROM_CHOICE("a subscription made or removed on the channel picked from the question"),
        DEVICE_COLOUR_FROM_NAME("a device painted from its name"),
        LONG_ONES_CHANNELS_FRESHENED("Long ones refreshed its channels"),
        DECODE_LIMITS_PURGED("old decode limits dropped once"),
        PROCESS_EXIT_READ("Android's record of why the app's process ended read and handled"),
        SOUND_WITH_NO_DECODER_TOLD("a file whose sound this phone has no decoder for said so"),
        SCREEN_PAGE_COMMAND("a play control or queue row pressed on the PC screen page"),
        SEGMENT_SKIPPED_ON_A_DEVICE("the Pi skipped a SponsorBlock segment on a TV or speaker"),
        RADIO_VARIETY("a radio picked with the variety dial above Familiar"),
        RADIO_RETUNED("a playing radio re-tuned from the queue"),
        UPDATE_ASKED_AT_THE_TAP("a tap on the update banner asked GitHub for the newest release first"),
        UPLOAD_RESUMED("a report or state that went on from where an earlier try stopped"),
        SWIPES_SWITCHED("the brightness and volume swipes switched off or on in the fullscreen player"),
        SAVED_PICTURE_DRAWN("a downloaded item's saved picture drawn while the network could not give it"),
        TIMER_ENDED("a timer of the clock came to its end"),
    }

    public data class Use(val feature: Feature, val atMs: Long, val inputs: String, val outcome: String)

    public interface Memory {
        public fun load(): List<Use>

        public fun save(uses: List<Use>)
    }

    private val lock = Any()
    private var memory: Memory? = null
    private var recording = false
    private var notRecordedBecause = "not set up yet"
    private var clockMs: () -> Long = System::currentTimeMillis
    private val seen = LinkedHashMap<Feature, Use>()

    public fun configure(
        realPhone: Boolean,
        notAPhoneBecause: String,
        memory: Memory,
        clockMs: () -> Long = System::currentTimeMillis,
    ) {
        synchronized(lock) {
            this.memory = memory
            this.clockMs = clockMs
            recording = realPhone
            notRecordedBecause = notAPhoneBecause
            seen.clear()
            if (realPhone) memory.load().forEach { seen[it.feature] = it }
        }
        if (realPhone) {
            Diag.log(TAG, "dewidebug first uses: recording on this phone; ${seen.size} already proved: ${names()}")
        } else {
            Diag.log(TAG, "dewidebug first uses: not recorded on this device ($notAPhoneBecause)")
        }
    }

    public fun note(feature: Feature, inputs: String, outcome: String) {
        val use: Use
        synchronized(lock) {
            if (!recording) return
            if (feature in seen) return
            use = Use(feature, clockMs(), inputs, outcome)
            seen[feature] = use
            runCatching { memory?.save(seen.values.toList()) }
                .onFailure { Diag.warn(TAG, "dewidebug first use of ${feature.name} could not be remembered", it) }
        }
        Vitals.add("firstUses.proved")
        Diag.log(
            TAG,
            "dewidebug first use on this phone: ${feature.name} (${feature.label}) " +
                "[inputs: $inputs] [outcome: $outcome]",
        )
    }

    public fun report(): Map<String, String> = synchronized(lock) {
        if (!recording) {
            return mapOf("firstUses" to "not recorded on this device: $notRecordedBecause")
        }
        val proved = seen.values.joinToString(" | ") {
            "${it.feature.name} at ${Instant.ofEpochMilli(it.atMs)} [inputs: ${it.inputs}] [outcome: ${it.outcome}]"
        }.ifEmpty { "none yet" }
        val waiting = Feature.entries.filter { it !in seen }.joinToString(", ") { it.name }.ifEmpty { "none" }
        mapOf("firstUses" to proved, "firstUses.notSeenYet" to waiting)
    }

    public fun resetForTest() {
        synchronized(lock) {
            memory = null
            recording = false
            notRecordedBecause = "not set up yet"
            clockMs = System::currentTimeMillis
            seen.clear()
        }
    }

    private fun names(): String = seen.keys.joinToString { it.name }.ifEmpty { "none" }

    private const val TAG = "first-use"

    public class InMemory(private var held: List<Use> = emptyList()) : Memory {
        override fun load(): List<Use> = held

        override fun save(uses: List<Use>) {
            held = uses
        }
    }

    public class FileMemory(private val file: File) : Memory {
        override fun load(): List<Use> {
            if (!file.exists()) return emptyList()
            return file.readLines().mapNotNull(::parse)
        }

        override fun save(uses: List<Use>) {
            file.parentFile?.mkdirs()
            file.writeText(uses.joinToString("\n") { line(it) })
        }

        private fun line(use: Use) =
            listOf(use.feature.name, use.atMs.toString(), flat(use.inputs), flat(use.outcome)).joinToString("\t")

        private fun flat(text: String) = text.replace('\t', ' ').replace('\n', ' ')

        private fun parse(line: String): Use? {
            val parts = line.split('\t')
            if (parts.size != FIELDS) return null
            val feature = Feature.entries.firstOrNull { it.name == parts[0] } ?: return null
            val at = parts[1].toLongOrNull() ?: return null
            return Use(feature, at, parts[INPUTS], parts[OUTCOME])
        }

        private companion object {
            const val FIELDS = 4
            const val INPUTS = 2
            const val OUTCOME = 3
        }
    }
}
