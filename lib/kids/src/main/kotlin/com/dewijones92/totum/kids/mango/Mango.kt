package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot

public class Mango(still: Boolean = false) {
    private val rig = Rig(still)
    private val bones = Bones()
    private val shapes = MangoBody()
    private var heart = Heart()
    public var still: Boolean by rig::still
    private var lastMs = 0L

    public fun mood(nowMs: Long): Mood = heart.mood(nowMs)

    public fun feels(what: Happening, nowMs: Long) {
        heart = heart.feels(what, nowMs)
    }

    public fun touched(at: Dot, nowMs: Long): Spot? {
        val spot = bones.spot(at.x, at.y)
        feels(if (spot == null) Happening.Touched else Happening.Tickle(spot), nowMs)
        return spot
    }

    public fun looksAt(finger: Dot?) {
        rig.finger = finger?.let { bones.looksTo(it.x, it.y) }
    }

    public fun moves(nowMs: Long) {
        rig.moves(heart.mood(nowMs), heart.sinceMs(nowMs), nowMs, nowMs - lastMs)
        lastMs = nowMs
        bones.follow(rig)
    }

    public fun draw(pen: Pen, nowMs: Long, wardrobe: Wardrobe = Wardrobe(), tiny: Boolean = false) {
        val lies = rig[Joint.LIES]
        val held = wardrobe.wearing(Wears.IN_THE_HAND)
        shapes.tail(pen, bones, rig)
        shapes.feet(pen, bones, rig)
        shapes.trunk(pen, bones, rig)
        pen.onTheTummy(held, bones.body, lies)
        shapes.scarf(pen, bones, rig, tiny)
        shapes.arm(pen, bones.leftArm)
        pen.around(bones.headX, bones.headY, bones.headTurned, wide = HEAD_SIZE, high = HEAD_SIZE) {
            val hat = wardrobe.wearing(Wears.ON_THE_HEAD)
            pen.head(rig, tiny, tuft = hat?.coversTheTuft != true)
            pen.overTheEyes(wardrobe.wearing(Wears.OVER_THE_EYES))
            pen.onTheHead(hat)
        }
        pen.inTheHand(held, bones.rightArm)
        shapes.arm(pen, bones.rightArm)
        if (heart.mood(nowMs) == Mood.Juggles) {
            val at = Pebble.at(bones, heart.sinceMs(nowMs))
            pen.pebble(at.x, at.y, nowMs * TUMBLES)
        }
    }

    private companion object {
        const val HEAD_SIZE = 1.1f
        const val TUMBLES = 0.3f
    }
}
