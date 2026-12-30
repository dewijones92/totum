package com.dewijones92.totum.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.family.FamilyTablet
import com.dewijones92.totum.data.family.nameOf
import com.dewijones92.totum.data.home.DeviceLabels
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/**
 * This device as one that a phone may control: whether it lets one ask, which one it is, and when it listens to it.
 * It listens while the app is in front or plays, and for ten minutes after that.
 */
class ControlledHere(
    private val controllers: WatchedAdopted,
    private val kidLocked: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    labels: StateFlow<DeviceLabels> = MutableStateFlow(DeviceLabels()),
    tabletWith: (onShown: (TvPairingShown?) -> Unit) -> FamilyTablet,
) {
    private val pairing = MutableStateFlow<TvPairingShown?>(null)
    private val open = MutableStateFlow(false)
    private val tablet: FamilyTablet = tabletWith(::show)

    /** The PIN to show, and what came of it. */
    val shown: StateFlow<TvPairingShown?> = pairing.asStateFlow()

    /** Whether a phone can ask now. Shut by the page that is left, by the kid lock, and by a phone that has agreed. */
    val asking: StateFlow<Boolean> = open.asStateFlow()

    /** The name of the phone that can change what plays here. */
    val controller: StateFlow<String?> = combine(controllers.agreed, labels) { agreed, labelled ->
        agreed.firstOrNull()?.let(labelled::nameOf)
    }.stateIn(scope, SharingStarted.Eagerly, controllers.all().firstOrNull()?.let(labels.value::nameOf))

    /** [active] is whether the app is in front or plays, and [changes] is everything the phone could want to see. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(active: Flow<Boolean>, changes: Flow<*>) {
        val near = active.distinctUntilChanged().transformLatest { now ->
            if (!now) delay(LISTENS_ON_FOR_MS)
            emit(now)
        }
        val wanted = combine(controllers.agreed, open) { _, _ -> tablet.listens }
        scope.launch {
            val listening = combine(near, wanted) { here, somebody -> here && somebody }.distinctUntilChanged()
            listening.collectLatest { listens ->
                Diag.log("family", "dewidebug this device listens for a phone: $listens")
                if (listens) tablet.run(changes)
            }
        }
        scope.launch { kidLocked.collect { if (it) letNobodyAsk() } }
    }

    /** False behind the kid lock. */
    fun letAPhoneAsk(): Boolean {
        if (kidLocked.value) return false
        pairing.value = null
        tablet.door.open()
        open.value = tablet.door.isOpen
        return true
    }

    fun letNobodyAsk() {
        tablet.door.shut()
        open.value = tablet.door.isOpen
        pairing.value = null
    }

    /** False behind the kid lock. */
    suspend fun end(): Boolean {
        if (kidLocked.value) return false
        tablet.end()
        return true
    }

    private fun show(shown: TvPairingShown?) {
        pairing.value = shown
        open.value = tablet.door.isOpen
    }

    private companion object {
        const val LISTENS_ON_FOR_MS = 600_000L
    }
}
