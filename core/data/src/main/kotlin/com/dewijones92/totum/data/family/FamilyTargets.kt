package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** The home server's devices, and the ones this phone controls among them, so that all the rest sees no difference. */
public class FamilyTargets(private val pi: TargetsApi, private val family: FamilyPhone) : TargetsApi by pi {
    override suspend fun targets(): HomeAnswer<TargetsAnswer> = targets(emptyList())

    override suspend fun targets(held: List<TargetState>): HomeAnswer<TargetsAnswer> = coroutineScope {
        val ours = async { family.look() }
        val theirs = pi.targets(held.filterNot { family.controls(it.target.id) })
        val seen = ours.await()
        if (theirs is HomeAnswer.Ok) HomeAnswer.Ok(theirs.value.copy(targets = theirs.value.targets + seen)) else theirs
    }

    override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
        queue(id, request, held = null)

    override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
        control(id, control, held = null)

    override suspend fun queue(id: String, request: TargetQueueRequest, held: TargetState?): HomeAnswer<TargetState> {
        if (!family.controls(id)) return pi.queue(id, request, held)
        val needed = request.copy(handed = emptyList(), places = null)
        return family.order(id) { FamilyOrder.Queue(needed, it) }
    }

    override suspend fun control(
        id: String,
        control: TargetControl,
        held: TargetState?,
    ): HomeAnswer<TargetState> {
        if (!family.controls(id)) return pi.control(id, control, held)
        return family.order(id) { FamilyOrder.Control(control, it) }
    }
}
