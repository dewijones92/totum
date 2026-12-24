package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeJobs
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.PiRouteMisses
import com.dewijones92.totum.data.home.PiVersionCheck
import com.dewijones92.totum.data.home.PiVersionVerdict
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.domain.StorageUsage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class HomeStatus(
    private val notices: HomeNotices,
    private val phoneVersion: String? = null,
    private val misses: PiRouteMisses = PiRouteMisses.process,
    private val onNewerPi: (AppVersion) -> Unit = {},
) {
    private val trouble = MutableStateFlow<List<HomeProblem>>(emptyList())
    val problems: StateFlow<List<HomeProblem>> = trouble.asStateFlow()
    private val space = MutableStateFlow<StorageUsage?>(null)
    val storage: StateFlow<StorageUsage?> = space.asStateFlow()
    private var read = false
    private var lastVersionReason: String? = null
    private var lastNewerPi: AppVersion? = null
    private var piVersionSeen = false
    private var lastPiVersion: String? = null

    fun read(answer: HomeJobs) {
        val done = answer.jobs.filter { it.state == HomeJobState.DONE }
        space.value = StorageUsage(done.size, done.sumOf { it.bytes }, answer.freeBytes)
        forgetMissesIfThePiChanged(answer.piVersion)
        val now = answer.problems + versionProblem(answer.piVersion)
        val before = trouble.value.map { it.key }.toSet()
        trouble.value = now
        if (now.map { it.key }.toSet() != before) {
            Diag.log("home", "home problems: ${now.joinToString { it.text }.ifEmpty { "none" }}")
        }
        if (read) now.filter { it.key !in before }.forEach { notices.problem(it.key, it.text) }
        read = true
    }

    private fun forgetMissesIfThePiChanged(piVersion: String?) {
        if (piVersionSeen && piVersion != lastPiVersion) {
            misses.clear("the Pi's version went from ${lastPiVersion ?: "none said"} to ${piVersion ?: "none said"}")
        }
        piVersionSeen = true
        lastPiVersion = piVersion
    }

    private fun versionProblem(piVersion: String?): List<HomeProblem> {
        val missed = misses.routes.value
        val verdict = PiVersionCheck.judge(phoneVersion, piVersion, missed)
        if (verdict.reason != lastVersionReason) {
            Diag.log(
                "home",
                "Pi version check: phone=$phoneVersion pi=$piVersion routesNotKnownByPi=${missed.size} -> " +
                    "${if (verdict is PiVersionVerdict.Apart) "banner" else "no banner"} (${verdict.reason})",
            )
            lastVersionReason = verdict.reason
        }
        val newerPi = (verdict as? PiVersionVerdict.PhoneBehind)?.pi
        if (newerPi != null && newerPi != lastNewerPi) onNewerPi(newerPi)
        lastNewerPi = newerPi
        return listOfNotNull((verdict as? PiVersionVerdict.Apart)?.problem)
    }
}
