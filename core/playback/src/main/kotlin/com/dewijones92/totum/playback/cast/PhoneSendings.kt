package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.Why

/**
 * Keeps the recorder of the device the phone sends to. While another device is still being connected to, the first one
 * plays on and stays the one that is told about. [tell] is called through [onMain].
 */
internal class PhoneSendings(
    private val onMain: (() -> Unit) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val tell: (List<Sending>) -> Unit,
) {
    private val times = UsualTimes()

    @Volatile
    private var coming: Pair<Receiver, SendingRecorder>? = null

    @Volatile
    var active: SendingRecorder? = null
        private set

    @Volatile
    private var onlySound: OnlySound? = null

    fun onlySound(now: OnlySound?) {
        onlySound = now
        listOfNotNull(active, coming?.second).forEach { it.onlySound = now }
    }

    fun connecting(to: Receiver) {
        val recorder = recorderFor(to)
        recorder.done(StepKind.FOUND)
        recorder.going(StepKind.CONNECTED)
        coming = to to recorder
    }

    fun didNotConnect(why: Why) {
        coming?.second?.failed(StepKind.CONNECTED, why)
        coming = null
    }

    fun connected(to: Receiver) {
        val mine = coming?.takeIf { (it, _) -> it.name == to.name && it.way == to.way }?.second ?: recorderFor(to)
        coming = null
        active = mine
        mine.receiver { to }
        mine.done(StepKind.FOUND)
        mine.done(StepKind.CONNECTED)
    }

    fun ended() {
        active = null
        tell(emptyList())
    }

    private fun recorderFor(to: Receiver): SendingRecorder {
        lateinit var mine: SendingRecorder
        mine = SendingRecorder(to, times, now, ComesFrom.PHONE) { all ->
            onMain { if (active === mine) tell(all) }
        }
        mine.onlySound = onlySound
        return mine
    }
}
