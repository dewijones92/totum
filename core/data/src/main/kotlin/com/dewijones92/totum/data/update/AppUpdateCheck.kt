package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

public sealed interface UpdateStatus {
    public data object NotChecked : UpdateStatus

    public data class NotApplicable(val installed: String) : UpdateStatus

    public data class Unknown(val installed: AppVersion, val detail: String) : UpdateStatus

    public data class UpToDate(val installed: AppVersion, val latest: AppVersion) : UpdateStatus

    public data class OutOfDate(val installed: AppVersion, val latest: Release) : UpdateStatus
}

public val UpdateStatus.latestKnown: AppVersion?
    get() = when (this) {
        is UpdateStatus.OutOfDate -> latest.version
        is UpdateStatus.UpToDate -> latest
        is UpdateStatus.NotApplicable, UpdateStatus.NotChecked, is UpdateStatus.Unknown -> null
    }

public data class Checked(val status: UpdateStatus, val problem: String?)

public class AppUpdateCheck(
    private val source: ReleaseSource,
    private val now: () -> Long = System::currentTimeMillis,
    private val installedNow: () -> String,
) {
    public constructor(
        installedName: String,
        source: ReleaseSource,
        now: () -> Long = System::currentTimeMillis,
    ) : this(source, now, { installedName })

    private val installedName: String get() = installedNow()
    private val installed: AppVersion? get() = AppVersion.parse(installedName)
    private val mutableStatus = MutableStateFlow(
        if (installed == null) UpdateStatus.NotApplicable(installedName) else UpdateStatus.NotChecked,
    )
    public val status: StateFlow<UpdateStatus> = mutableStatus.asStateFlow()

    @Volatile private var lastCheckedAtMs: Long? = null

    @Volatile private var lastAnsweredAtMs: Long? = null

    @Volatile private var lastGlancedAtMs: Long? = null

    @Volatile private var lastProblem: String? = null

    private val lock = Any()
    private var asked = 0L
    private var newestAnswered = 0L

    public suspend fun checkNow(reason: String): UpdateStatus = lookUp(reason).status

    public suspend fun lookUp(reason: String): Checked {
        val version = installed ?: return Checked(mutableStatus.value, null).also {
            Diag.log(TAG, "not checking for an update ($reason): installed \"$installedName\" is not a release build")
        }
        val turn = synchronized(lock) {
            lastCheckedAtMs = now()
            ++asked
        }
        val lookup = source.latest()
        return synchronized(lock) { settle(version, turn, lookup, reason) }
    }

    private fun settle(version: AppVersion, turn: Long, lookup: ReleaseLookup, reason: String): Checked {
        val before = mutableStatus.value
        if (turn < newestAnswered) {
            Diag.log(
                TAG,
                "dewidebug late answer to check $turn ($reason) ignored, check $newestAnswered has answered since: " +
                    "it said ${describe(lookup)}, kept ${describe(before)}",
            )
            return Checked(before, null)
        }
        val verdict = when (lookup) {
            is ReleaseLookup.Found -> {
                newestAnswered = turn
                lastAnsweredAtMs = now()
                lastProblem = null
                judge(version, lookup.release)
            }
            is ReleaseLookup.Unavailable -> {
                lastProblem = lookup.detail
                when (before) {
                    is UpdateStatus.OutOfDate, is UpdateStatus.UpToDate -> before
                    else -> UpdateStatus.Unknown(version, lookup.detail)
                }
            }
        }
        val problem = lastProblem
        Diag.log(
            TAG,
            "checked ($reason): installed=$version -> ${describe(verdict)}" +
                problem?.let { " [lookup failed: $it]" }.orEmpty(),
        )
        mutableStatus.value = verdict
        return Checked(verdict, problem)
    }

    /** Until it is cancelled: for as long as Totum is on the screen. */
    public suspend fun watchAtTheFront(every: Duration) {
        while (true) {
            checkAtTheFront()
            delay(every)
        }
    }

    public suspend fun checkAtTheFront() {
        if (installed == null || glance()) return
        val at = now()
        val sinceAsked = lastCheckedAtMs?.let { at - it }
        val sinceAnswered = lastAnsweredAtMs?.let { at - it }
        val notAsking = when {
            sinceAsked == null -> "the check at launch has not run yet"
            sinceAsked in 0 until ASK_AGAIN_AFTER.inWholeMilliseconds -> "GitHub was asked ${sinceAsked}ms ago"
            sinceAnswered != null && sinceAnswered in 0 until ANSWER_KEEPS_FOR.inWholeMilliseconds ->
                "GitHub answered ${sinceAnswered}ms ago"
            else -> null
        }
        if (notAsking != null) {
            Diag.log(TAG, "dewidebug app at the front: not checking for an update, $notAsking")
            return
        }
        checkNow("app at the front, last answer ${sinceAnswered?.let { "${it}ms ago" } ?: "never"}")
    }

    /** True when GitHub said which release is the newest. The release itself is only asked for when it is a new one. */
    private suspend fun glance(): Boolean {
        val known = mutableStatus.value.latestKnown ?: return false
        val at = now()
        if (lastGlancedAtMs?.let { at - it in 0 until GLANCE_AGAIN_AFTER.inWholeMilliseconds } == true) return true
        val newest = source.newestTag()?.let(AppVersion::parse) ?: return false
        lastGlancedAtMs = at
        if (newest > known) {
            checkNow("app at the front, and v$newest is out")
        } else {
            Diag.log(TAG, "dewidebug app at the front: the newest is still v$newest, known=v$known")
        }
        return true
    }

    public suspend fun newerBuildSeen(seen: AppVersion, where: String) {
        val latestKnown = mutableStatus.value.latestKnown
        if (latestKnown != null && latestKnown >= seen) {
            Diag.log(TAG, "$where runs $seen; not asking GitHub again, v$latestKnown is already known")
            return
        }
        checkNow("$where runs $seen")
    }

    public suspend fun keepChecking(interval: Duration) {
        checkNow("at launch")
        while (true) {
            delay(interval)
            checkNow("every $interval")
        }
    }

    public fun diagnostics(): Map<String, String> = buildMap {
        put("update.installed", installedName)
        put("update.status", describe(mutableStatus.value))
        put("update.checkedAtMs", lastCheckedAtMs?.toString() ?: "never")
        put("update.answeredAtMs", lastAnsweredAtMs?.toString() ?: "never")
        put("update.glancedAtMs", lastGlancedAtMs?.toString() ?: "never")
        put("update.lastProblem", lastProblem ?: "none")
    }

    private companion object {
        const val TAG = "update"
        val GLANCE_AGAIN_AFTER = 1.minutes
        val ASK_AGAIN_AFTER = 5.minutes
        val ANSWER_KEEPS_FOR = 15.minutes

        fun judge(installed: AppVersion, latest: Release): UpdateStatus =
            if (latest.version > installed) {
                UpdateStatus.OutOfDate(installed, latest)
            } else {
                UpdateStatus.UpToDate(installed, latest.version)
            }

        fun describe(lookup: ReleaseLookup): String = when (lookup) {
            is ReleaseLookup.Found -> "v${lookup.release.version}"
            is ReleaseLookup.Unavailable -> "nothing (${lookup.detail})"
        }

        fun describe(status: UpdateStatus): String = when (status) {
            UpdateStatus.NotChecked -> "not checked yet"
            is UpdateStatus.NotApplicable -> "not a release build (${status.installed})"
            is UpdateStatus.Unknown -> "unknown: ${status.detail}"
            is UpdateStatus.UpToDate -> "up to date (latest release v${status.latest})"
            is UpdateStatus.OutOfDate ->
                "OUT OF DATE: v${status.latest.version} is out " +
                    "(published ${status.latest.publishedAt ?: "at an unknown time"})"
        }
    }
}
