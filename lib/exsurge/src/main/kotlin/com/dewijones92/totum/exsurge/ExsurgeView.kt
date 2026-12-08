package com.dewijones92.totum.exsurge

import com.dewijones92.totum.exsurge.ExsurgeState.Dormant
import com.dewijones92.totum.exsurge.ExsurgeState.Off
import com.dewijones92.totum.exsurge.ExsurgeState.OnBreak
import com.dewijones92.totum.exsurge.ExsurgeState.Paused
import com.dewijones92.totum.exsurge.ExsurgeState.Rising
import com.dewijones92.totum.exsurge.ExsurgeState.Sitting
import com.dewijones92.totum.exsurge.ExsurgeState.Snoozed
import com.dewijones92.totum.exsurge.ExsurgeState.Summoned
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.Duration
import java.time.Instant

public enum class Mood { CONTENT, SUMMONING, CHEERING, COUNTING, FREEING, WOUNDED, SLEEPING, WEEPING }

public val WALKING_SHOWN_FOR: Duration = Duration.ofMinutes(2)

public fun ExsurgeState.walkingAt(at: Instant): Boolean =
    this is Sitting && walkedAt?.let { !at.isBefore(it) && Duration.between(it, at) < WALKING_SHOWN_FOR } == true

private fun ExsurgeState.walkShownAt(at: Instant, stepAware: Boolean): Boolean = stepAware && walkingAt(at)

public fun moodOf(state: ExsurgeState, at: Instant, stepAware: Boolean): Mood = when (state) {
    Off, is Paused -> Mood.WEEPING
    is Dormant -> Mood.SLEEPING
    is Sitting -> when {
        state.walkShownAt(at, stepAware) -> Mood.CHEERING
        state.after == OutcomeKind.COMPLETED && Duration.between(state.since, at) < FREEING_FOR -> Mood.FREEING
        state.after == OutcomeKind.SKIPPED || state.after == OutcomeKind.MISSED -> Mood.WOUNDED
        else -> Mood.CONTENT
    }
    is Summoned, is Snoozed -> Mood.SUMMONING
    is Rising -> Mood.CHEERING
    is OnBreak -> Mood.COUNTING
}

private val FREEING_FOR: Duration = Duration.ofMinutes(1)

public sealed interface BannerLine {
    public data object Off : BannerLine
    public data class Sleeping(val backAt: Instant?) : BannerLine
    public data class Paused(val until: Instant) : BannerLine
    public data class Sitting(val summonsAt: Instant?, val satMinutes: Long, val limitMinutes: Int) : BannerLine
    public data class Walking(
        val summonsAt: Instant?,
        val resetAgo: Duration,
        val steadyMinutes: Int,
        val steadyNeeded: Int,
    ) : BannerLine
    public data class Summoned(val call: Int, val snoozes: Int) : BannerLine
    public data class Snoozed(val until: Instant) : BannerLine
    public data class Rising(val steps: Int, val needed: Int) : BannerLine
    public data class OnBreak(val endsAt: Instant, val steps: Int, val lengthMinutes: Int) : BannerLine
}

public fun bannerLineOf(
    state: ExsurgeState,
    at: Instant,
    context: ExsurgeContext,
    steadyMinutes: Int = 0,
): BannerLine {
    val settings = context.settings
    return when (state) {
        Off -> BannerLine.Off
        is Dormant -> BannerLine.Sleeping(state.resumesAt)
        is Paused -> BannerLine.Paused(state.until)
        is Sitting -> {
            val summonsAt = (state.since + state.length(settings))
                .takeIf { state.oneOff || it.isBefore(settings.activeEndAfter(state.since, context.zone)) }
            if (state.walkShownAt(at, settings.stepAwareClock)) {
                BannerLine.Walking(
                    summonsAt = summonsAt,
                    resetAgo = state.walkedAt?.let { Duration.between(it, at) } ?: Duration.ZERO,
                    steadyMinutes = steadyMinutes,
                    steadyNeeded = settings.steadyWalkMinutes,
                )
            } else {
                BannerLine.Sitting(
                    summonsAt = summonsAt,
                    satMinutes = Duration.between(state.since, at).toMinutes().coerceAtLeast(0),
                    limitMinutes = state.limitMinutes(settings),
                )
            }
        }
        is Summoned -> BannerLine.Summoned(state.call, state.summons.snoozes)
        is Snoozed -> BannerLine.Snoozed(state.until)
        is Rising -> BannerLine.Rising(state.steps, context.stepsToRise)
        is OnBreak -> BannerLine.OnBreak(
            state.endsAt(settings),
            state.steps,
            state.length(settings).toMinutes().toInt()
        )
    }
}

public sealed interface BannerChip {
    public data class Countdown(val until: Instant) : BannerChip
    public data class Steps(val steps: Int, val needed: Int) : BannerChip
    public data class Walking(val steadyMinutes: Int, val needed: Int) : BannerChip
    public data object Go : BannerChip
    public data object Off : BannerChip
    public data object Asleep : BannerChip
}

public fun bannerChipOf(line: BannerLine): BannerChip = when (line) {
    BannerLine.Off -> BannerChip.Off
    is BannerLine.Sleeping -> BannerChip.Asleep
    is BannerLine.Paused -> BannerChip.Countdown(line.until)
    is BannerLine.Sitting -> line.summonsAt?.let(BannerChip::Countdown) ?: BannerChip.Asleep
    is BannerLine.Walking -> BannerChip.Walking(line.steadyMinutes, line.steadyNeeded)
    is BannerLine.Summoned -> BannerChip.Go
    is BannerLine.Snoozed -> BannerChip.Countdown(line.until)
    is BannerLine.Rising -> if (line.needed > 0) BannerChip.Steps(line.steps, line.needed) else BannerChip.Go
    is BannerLine.OnBreak -> BannerChip.Countdown(line.endsAt)
}

public enum class BannerAction { TURN_ON, SUMMON_NOW, RESTART_CLOCK, GO, PAUSE_HOUR }

public fun bannerActionsOf(state: ExsurgeState, enabled: Boolean, pauseAvailable: Boolean): List<BannerAction> =
    buildList {
        if (!enabled) add(BannerAction.TURN_ON)
        when (state) {
            Off, is Sitting, is Dormant, is Paused -> {
                add(BannerAction.SUMMON_NOW)
                add(BannerAction.RESTART_CLOCK)
            }
            is Snoozed -> add(BannerAction.GO)
            is Summoned, is Rising, is OnBreak -> Unit
        }
        if (pauseAvailable) add(BannerAction.PAUSE_HOUR)
    }

public object ExsurgeCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val outcomes = ListSerializer(BreakOutcome.serializer())

    public fun encodeMemory(memory: ExsurgeMemory): String = json.encodeToString(ExsurgeMemory.serializer(), memory)
    public fun decodeMemory(text: String): ExsurgeMemory = json.decodeFromString(ExsurgeMemory.serializer(), text)
    public fun encodeSettings(settings: ExsurgeSettings): String =
        json.encodeToString(ExsurgeSettings.serializer(), settings)
    public fun decodeSettings(text: String): ExsurgeSettings {
        val element = json.parseToJsonElement(text)
        val settings = json.decodeFromJsonElement(ExsurgeSettings.serializer(), element)
        val beforeRouteVersion = element is JsonObject &&
            ExsurgeSettings.DESTINATION_ROUTE_VERSION_KEY !in element
        return (if (beforeRouteVersion) settings.fromBeforeRouteVersion() else settings).validated()
    }
    public fun encodeSettingsLog(log: SettingsLog): String = json.encodeToString(SettingsLog.serializer(), log)
    public fun decodeSettingsLog(text: String): SettingsLog = json.decodeFromString(SettingsLog.serializer(), text)
    public fun settingsDiff(old: ExsurgeSettings, new: ExsurgeSettings): String {
        val before = json.encodeToJsonElement(ExsurgeSettings.serializer(), old).jsonObject
        val after = json.encodeToJsonElement(ExsurgeSettings.serializer(), new).jsonObject
        return after.filter { (field, value) -> before[field] != value }
            .entries.joinToString("; ") { (field, value) -> "$field ${before[field]} -> $value" }
    }
    public fun encodeOutcomes(list: List<BreakOutcome>): String = json.encodeToString(outcomes, list)
    public fun decodeOutcomes(text: String): List<BreakOutcome> = json.decodeFromString(outcomes, text)
}
