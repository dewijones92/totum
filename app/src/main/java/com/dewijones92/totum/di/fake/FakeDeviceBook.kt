package com.dewijones92.totum.di.fake

import com.dewijones92.totum.data.home.DeviceBook
import com.dewijones92.totum.data.home.DeviceBookApi
import com.dewijones92.totum.data.home.DeviceTold
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.KnownDevice

/** A home server's book about the devices, with the real rules. [instead] is what it answers to everything. */
class FakeDeviceBook(private val nowMs: () -> Long = System::currentTimeMillis) : DeviceBookApi {
    var book = DeviceBook()
    var instead: HomeAnswer.No? = null

    /** Runs before it says what it knows, so that the answer can be waited for. */
    var beforeAnswering: suspend () -> Unit = {}

    override suspend fun about(signedIn: List<String>): HomeAnswer<List<KnownDevice>> {
        beforeAnswering()
        return instead ?: HomeAnswer.Ok(book.devices.filter { it.signIn in signedIn })
    }

    override suspend fun tell(told: DeviceTold): HomeAnswer<Unit> = change { it.hear(told, nowMs()) }

    override suspend fun forget(signIn: String): HomeAnswer<Unit> = change { it.forget(signIn) }

    private fun change(how: (DeviceBook) -> DeviceBook): HomeAnswer<Unit> {
        instead?.let { return it }
        book = how(book)
        return HomeAnswer.Ok(Unit)
    }
}
