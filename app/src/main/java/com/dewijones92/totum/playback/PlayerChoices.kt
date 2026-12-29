package com.dewijones92.totum.playback

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.KEY_SPEECH_GATE
import com.dewijones92.totum.backup.withExtra
import com.dewijones92.totum.common.Diag

/** What is chosen on the player and holds for everything played. Null: never chosen on this phone. */
internal data class PlayerChoices(
    val speed: Float? = null,
    val skipSilence: Boolean? = null,
    val boost: VolumeBoost? = null,
)

/** What a restore adds: only what was never chosen here, because a speed changes when you change it and never else. */
internal fun PlayerChoices.whereNotChosen(here: PlayerChoices) = PlayerChoices(
    speed = speed.takeIf { here.speed == null },
    skipSilence = skipSilence.takeIf { here.skipSilence == null },
    boost = boost.takeIf { here.boost == null },
)

internal fun encodePlayerChoices(choices: PlayerChoices): String? = listOfNotNull(
    choices.speed?.let { "$SPEED=$it" },
    choices.skipSilence?.let { "$SKIP_SILENCE=$it" },
    choices.boost?.let { "$BOOST=${it.name}" },
).joinToString(",").takeIf { it.isNotEmpty() }

/** A part that cannot be read counts as not in the file. */
internal fun decodePlayerChoices(text: String): PlayerChoices {
    val parts = text.split(",").associate { it.substringBefore("=").trim() to it.substringAfter("=", "").trim() }
    return PlayerChoices(
        speed = parts[SPEED]?.toFloatOrNull()?.takeIf { it in SPEEDS },
        skipSilence = parts[SKIP_SILENCE]?.toBooleanStrictOrNull(),
        boost = VolumeBoost.entries.firstOrNull { it.name == parts[BOOST] },
    )
}

internal fun BackupService.BackupSettings.withPlayerChoices(
    speeds: SharedPrefsPlaybackSpeedStore,
    boosts: SharedPrefsVolumeBoostStore,
): BackupService.BackupSettings = withPlayerChoicesOf(
    read = { PlayerChoices(speeds.speedChosen(), speeds.skipSilenceChosen(), boosts.boostChosen()) },
    add = { added ->
        speeds.addRestored(added.speed, added.skipSilence)
        added.boost?.let(boosts::addRestored)
    },
)

internal fun BackupService.BackupSettings.withPlayerChoicesOf(
    read: () -> PlayerChoices,
    add: (PlayerChoices) -> Unit,
): BackupService.BackupSettings {
    val withChoices = withExtra(
        key = KEY,
        tag = "playback",
        what = "the speed, skip silence and volume boost",
        read = { encodePlayerChoices(read()) },
        apply = { text ->
            val saved = decodePlayerChoices(text)
            val here = read()
            val added = saved.whereNotChosen(here)
            Diag.log("playback", "backup restore: the file has $saved, chosen on this phone $here, so it adds $added")
            add(added)
        },
    )
    return object : BackupService.BackupSettings by withChoices {
        override fun restore(values: Map<String, String>) = withChoices.restore(values.speechAwareAsEvenOut())
    }
}

internal fun Map<String, String>.speechAwareAsEvenOut(): Map<String, String> {
    val choices = get(KEY)?.let(::decodePlayerChoices)
    val boost = choices?.boost?.afterSpeechAware(get(KEY_SPEECH_GATE))
    if (choices == null || boost == choices.boost) return this
    Diag.log("boost", "backup restore: the file has a speech-aware boost (${get(KEY_SPEECH_GATE)}), read as $boost")
    return this + listOfNotNull(encodePlayerChoices(choices.copy(boost = boost))?.let { KEY to it })
}

private const val KEY = "player-choices.v1"
private const val SPEED = "speed"
private const val SKIP_SILENCE = "skipSilence"
private const val BOOST = "boost"

/** What the player itself takes (`Media3PlaybackController`). */
private val SPEEDS = 0.5f..3.0f
