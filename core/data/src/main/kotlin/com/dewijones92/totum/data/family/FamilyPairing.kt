package com.dewijones92.totum.data.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import com.dewijones92.totum.playback.cast.family.FamilyDoor
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.IOException

/** How this phone comes to control a device: by the PIN that the device shows on its own page for this. */
public class FamilyPairing(
    private val me: () -> FamilyId,
    private val relay: FamilyRelayApi,
    private val adopted: AdoptedMemory,
    private val waiting: CoroutineDispatcher = Dispatchers.IO,
) {
    public suspend fun askToControl(id: String): TvAnswer<TvCalls.PinAsked> = withContext(waiting) {
        callsTo(id).startPairing(me().id, me().name)
    }

    public suspend fun finish(asked: TvCalls.PinAsked, device: FamilyId, signIn: String?, pin: String): TvAnswer<Unit> =
        withContext(waiting) {
            when (val answer = callsTo(device.id).finishPairing(asked, me().id, pin)) {
                is TvAnswer.Yes -> {
                    adopted.keep(Adopted(device.id, device.name, answer.value, signIn))
                    Diag.log("family", "dewidebug this phone controls ${device.id} now")
                    TvAnswer.Yes(Unit)
                }
                is TvAnswer.No -> answer
                is TvAnswer.Silent -> answer
            }
        }

    private fun callsTo(id: String): TvCalls = FamilyDoor.callsTo(id) { path ->
        val asked = FamilyAsk(id, me().id, FamilyWire.PAIR, parts = listOf(path))
        when (val passed = runBlocking { relay.ask(asked) }) {
            is HomeAnswer.No -> throw IOException(passed.reason)
            is HomeAnswer.Ok -> {
                val parts = passed.value.answer?.parts.orEmpty()
                val status = parts.firstOrNull()?.toIntOrNull()
                if (status == null || parts.size != 2) throw IOException("${passed.value.how}")
                UpnpAnswer(status, parts[1])
            }
        }
    }
}
