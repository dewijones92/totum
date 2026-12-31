package com.dewijones92.totum.di.fake

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.data.home.SignedInDevicesApi
import com.dewijones92.totum.data.home.TvToken

/** A home server's list of sign-ins. A device in [refusing] stays on it, with that answer. */
class FakeSignedInDevices(var devices: List<SignedInDevice> = emptyList()) : SignedInDevicesApi {
    var instead: HomeAnswer.No? = null
    val refusing = mutableMapOf<String, HomeAnswer.No>()
    val asked = mutableListOf<String>()

    /** Runs before each answer to a sign-out, for a look at what is shown while it is waited for. */
    var beforeAnswering: suspend (id: String) -> Unit = {}

    /** Runs before each list is given, so that one can be waited for. */
    var beforeListing: suspend () -> Unit = {}

    override suspend fun list(): HomeAnswer<List<SignedInDevice>> {
        beforeListing()
        return instead ?: HomeAnswer.Ok(devices)
    }

    override suspend fun signOut(id: String): HomeAnswer<Unit> {
        asked += id
        beforeAnswering(id)
        refusing[id]?.let { return it }
        devices = devices.filterNot { it.id == id }
        return HomeAnswer.Ok(Unit)
    }

    override suspend fun letATvIn(id: String, name: String, visit: Boolean): HomeAnswer<TvToken> {
        asked += "let in $id as ${if (visit) "a visit" else "mine"}"
        beforeAnswering(id)
        return refusing["let in"] ?: HomeAnswer.Ok(TvToken("a-made-up-token-for-$id"))
    }
}
