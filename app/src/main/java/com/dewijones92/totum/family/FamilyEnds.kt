package com.dewijones92.totum.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.family.Adopted
import com.dewijones92.totum.data.family.StillThere
import com.dewijones92.totum.data.family.stillThere
import com.dewijones92.totum.data.home.DeviceBook
import com.dewijones92.totum.data.home.DeviceBookApi
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.data.home.SignedInDevicesApi
import com.dewijones92.totum.homeserver.DeviceLabelStore

/** Ends the agreements of a device that is signed out of the home server, on either side of them (ADR 344). */
class FamilyEnds(
    private val me: () -> String,
    devices: WatchedAdopted,
    controllers: WatchedAdopted,
    private val signedIn: SignedInDevicesApi,
    private val book: DeviceBookApi,
    private val labels: DeviceLabelStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val agreements = listOf(devices, controllers)
    private var lookedAtMs: Long? = null

    /** Asks the home server once an hour at most, and never when there is no agreement. */
    suspend fun look() {
        if (agreements.all { it.all().isEmpty() }) return
        val now = nowMs()
        if (lookedAtMs?.let { now - it in 0 until LOOKS_EVERY_MS } == true) return
        lookedAtMs = now
        val list = signedIn.list()
        if (list is HomeAnswer.Ok) labels.change { it.following(list.value) }
        val known = knownOf(list)
        agreements.forEach { memory ->
            memory.all().forEach { memory.judge(it, it.stillThere(me(), list, known, now)) }
        }
    }

    private suspend fun knownOf(list: HomeAnswer<List<SignedInDevice>>): HomeAnswer<DeviceBook> = when (list) {
        is HomeAnswer.No -> list
        is HomeAnswer.Ok -> when (val told = book.about(list.value.map { it.id })) {
            is HomeAnswer.No -> told
            is HomeAnswer.Ok -> HomeAnswer.Ok(DeviceBook(told.value))
        }
    }

    private fun WatchedAdopted.judge(adopted: Adopted, there: StillThere) = when (there) {
        is StillThere.Yes -> if (there.adopted != adopted) keep(there.adopted) else Unit
        StillThere.Gone -> end(adopted.id, "it is signed out for an hour and more")
        StillThere.NotKnown -> Unit
    }

    fun signedOut(signIn: String) = agreements.forEach { memory ->
        memory.all().filter { it.signIn == signIn }.forEach { memory.end(it.id, "a person signed it out") }
    }

    fun thisOneSignedOut() = agreements.forEach { memory ->
        memory.all().forEach { memory.end(it.id, "this device is signed out") }
    }

    private fun WatchedAdopted.end(id: String, why: String) {
        forget(id)
        Diag.log("family", "dewidebug the agreement with $id is over: $why")
    }

    private companion object {
        const val LOOKS_EVERY_MS = 3_600_000L
    }
}

/** The same list of sign-ins, whose sign-outs somebody else has to hear of. */
class HeardSignOuts(private val real: SignedInDevicesApi, private val heard: (String) -> Unit) :
    SignedInDevicesApi by real {
    override suspend fun signOut(id: String): HomeAnswer<Unit> =
        real.signOut(id).also { if (it is HomeAnswer.Ok) heard(id) }
}
