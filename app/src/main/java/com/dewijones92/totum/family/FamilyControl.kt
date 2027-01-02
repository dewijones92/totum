package com.dewijones92.totum.family

import com.dewijones92.totum.data.family.FamilyPairing
import com.dewijones92.totum.data.family.FamilyPhone

/** Everything behind one signed-in device controlling another: the phone's side of it and the other one's (ADR 344). */
class FamilyControl(
    /** The devices that this one controls. */
    val devices: WatchedAdopted,
    val phone: FamilyPhone,
    val pairing: FamilyPairing,
    val ends: FamilyEnds,
    here: () -> ControlledHere,
) {
    /** This device, as one that is controlled. */
    val here: ControlledHere by lazy(here)
}
