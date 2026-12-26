package com.dewijones92.totum.playlists

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.playlist.shared.PlaylistSharing
import com.dewijones92.totum.data.playlist.shared.SharingSign
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PiSays
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.idOnThePi
import com.dewijones92.totum.tell.Withdraws
import com.dewijones92.totum.ui.playlist.offersAbout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** When the playlists are made the same as on the other devices (ADR 296): at these moments, and never on a clock. */
class SharingMoments(
    val on: StateFlow<Boolean>,
    val signedIn: Flow<Boolean>,
    val screenShown: Flow<Boolean>,
    val online: Flow<Boolean>,
)

/** What this device can play of a file that another one holds. */
class CopiesOfFiles(val onThePi: Flow<PiKnowledge>, val here: Flow<Map<MediaItemId, DownloadState>>)

class SharedPlaylists(
    val sharing: PlaylistSharing,
    private val moments: SharingMoments,
    copies: CopiesOfFiles,
    private val scope: CoroutineScope,
    private val offers: Withdraws,
    private val afterAChangeMs: Long = AFTER_A_CHANGE_MS,
    private val atTheStart: suspend () -> Unit = {},
) {
    /** Items that are a file on another device with no copy on the Pi or here, and what to call that device. */
    val filesElsewhere: StateFlow<Map<MediaItemId, String>> =
        combine(sharing.onlyOn, copies.onThePi, copies.here) { files, pi, here ->
            files.filterKeys { pi.about(it.idOnThePi) !is PiSays.HasIt && here[it] !is DownloadState.Downloaded }
        }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val lastSign: StateFlow<SharingSign?> = sharing.sign.stateIn(scope, SharingStarted.Eagerly, null)

    private val unreadable: StateFlow<Int> = sharing.unreadable.stateIn(scope, SharingStarted.Eagerly, 0)

    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch { atTheStart() }
        scope.launch { takeBackOffersOfWhatGoes() }
        moments.on.drop(1).onEach { on -> if (on) sharing.sync("it was switched on") else sharing.stop() }
            .launchIn(scope)
        moments.screenShown.distinctUntilChanged().filter { it }.onEach { sharing.sync("the app came to the front") }
            .launchIn(scope)
        moments.online.distinctUntilChanged().drop(1).filter { it }.onEach { sharing.sync("the network is back") }
            .launchIn(scope)
        moments.signedIn.distinctUntilChanged().drop(1).filter { it }.onEach { sharing.sync("signed in to the Pi") }
            .launchIn(scope)
        sharing.waiting.distinctUntilChanged().filter { it > 0 }.debounce(afterAChangeMs)
            .onEach { if (sharing.waiting.first() > 0) sharing.sync("a change here") }
            .launchIn(scope)
    }

    /** A playlist also goes because another device deleted it, and then nothing can be put back in it here. */
    private suspend fun takeBackOffersOfWhatGoes() {
        var before = emptySet<PlaylistId>()
        sharing.store.observePlaylists().collect { lists ->
            val now = lists.mapTo(HashSet()) { it.id }
            (before - now).forEach { offers.withdraw(it.offersAbout, "its playlist is gone, here or elsewhere") }
            before = now
        }
    }

    fun syncSoon(why: String) {
        scope.launch { sharing.sync(why) }
    }

    fun bringBack(shared: String) {
        scope.launch {
            sharing.bringBack(shared)
            sharing.sync("bring back")
        }
    }

    fun heardOfNumber(number: String?) {
        scope.launch { sharing.heardOfNumber(number) }
    }

    fun diagnostics(): Map<String, String> = mapOf(
        "playlists.shared" to (lastSign.value?.words() ?: "not read yet"),
        "playlists.filesElsewhere" to filesElsewhere.value.size.toString(),
        "playlists.onlyANewerAppCanRead" to unreadable.value.toString(),
    )

    private fun SharingSign.words(): String = when (this) {
        SharingSign.Off -> "off"
        SharingSign.NoHomeServer -> "no home server"
        SharingSign.NotSignedIn -> "not signed in"
        SharingSign.NoCopy -> "no copy could be kept in Downloads, so not joined"
        is SharingSign.Asking -> if (joining) "joining for the first time" else "asking"
        is SharingSign.Same -> "same everywhere at $atMs"
        is SharingSign.NotNow -> "not now: $waiting change(s) wait, last the same at $heardAtMs, Pi too old=$piTooOld"
    }

    init {
        lastSign.map { it?.kind() }.distinctUntilChanged()
            .onEach { Diag.log("playlists", "dewidebug sharing is now ${lastSign.value?.words() ?: "not read yet"}") }
            .launchIn(scope)
    }

    private fun SharingSign.kind(): String = this::class.simpleName.orEmpty()

    private companion object {
        const val AFTER_A_CHANGE_MS = 3_000L
    }
}
