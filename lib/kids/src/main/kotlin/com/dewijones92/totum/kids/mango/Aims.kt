@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.mango.Joint.BROWS
import com.dewijones92.totum.kids.mango.Joint.CHEEK
import com.dewijones92.totum.kids.mango.Joint.COILS
import com.dewijones92.totum.kids.mango.Joint.HEAD
import com.dewijones92.totum.kids.mango.Joint.JAW
import com.dewijones92.totum.kids.mango.Joint.LEAN
import com.dewijones92.totum.kids.mango.Joint.LEFT_EAR
import com.dewijones92.totum.kids.mango.Joint.LEFT_ELBOW
import com.dewijones92.totum.kids.mango.Joint.LEFT_SHOULDER
import com.dewijones92.totum.kids.mango.Joint.LIDS
import com.dewijones92.totum.kids.mango.Joint.LIES
import com.dewijones92.totum.kids.mango.Joint.LIFT
import com.dewijones92.totum.kids.mango.Joint.LOOK_X
import com.dewijones92.totum.kids.mango.Joint.LOOK_Y
import com.dewijones92.totum.kids.mango.Joint.REACH
import com.dewijones92.totum.kids.mango.Joint.RIGHT_EAR
import com.dewijones92.totum.kids.mango.Joint.RIGHT_ELBOW
import com.dewijones92.totum.kids.mango.Joint.RIGHT_SHOULDER
import com.dewijones92.totum.kids.mango.Joint.ROUND_MOUTH
import com.dewijones92.totum.kids.mango.Joint.SCARF
import com.dewijones92.totum.kids.mango.Joint.TAIL_MIDDLE
import com.dewijones92.totum.kids.mango.Joint.TAIL_ROOT
import com.dewijones92.totum.kids.mango.Joint.TAIL_TIP
import com.dewijones92.totum.kids.mango.Joint.TALL
import com.dewijones92.totum.kids.mango.Joint.TONGUE
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal fun aimAt(mood: Mood, into: FloatArray) {
    Joint.entries.forEach { into[it.ordinal] = it.rest }
    aimsOf(mood).forEach { (joint, value) -> into[joint.ordinal] = value }
    if (mood is Mood.Points) into.pointing(mood)
}

@Suppress("CyclomaticComplexMethod")
private fun aimsOf(mood: Mood): Map<Joint, Float> = when (mood) {
    Mood.Rests -> emptyMap()
    Mood.Listens -> LISTENS
    Mood.Thinks -> THINKS
    is Mood.Points -> POINTS
    is Mood.Dances -> DANCES
    Mood.Juggles -> JUGGLES
    Mood.Sleeps -> SLEEPS
    Mood.Yawns -> YAWNS
    Mood.Cheers -> CHEERS
    Mood.Curious -> CURIOUS
    Mood.Surprised -> SURPRISED
    Mood.Slides -> SLIDES
    is Mood.Tickled -> GIGGLES.getValue(mood.spot).let { it[mood.nth.mod(it.size)] }
}

private fun FloatArray.pointing(mood: Mood.Points) {
    val right = mood.at.x >= 0f
    val up = (if (right) OVER_THE_TAIL else 86f) - mood.at.y.coerceIn(-1f, 1f) * 26f
    this[(if (right) RIGHT_SHOULDER else LEFT_SHOULDER).ordinal] = up
    this[(if (right) RIGHT_ELBOW else LEFT_ELBOW).ordinal] = 4f
    this[REACH.ordinal] = if (right) 1f else -1f
    this[LOOK_X.ordinal] = if (right) 1f else -1f
    this[LOOK_Y.ordinal] = mood.at.y.coerceIn(-1f, 1f)
    this[HEAD.ordinal] = if (right) 8f else -8f
    this[LEAN.ordinal] = if (right) 6f else -6f
    this[SCARF.ordinal] = if (right) 0f else TO_THE_OTHER_SIDE
    this[TAIL_MIDDLE.ordinal] = if (right) OUT_OF_THE_WAY else 0f
}

internal fun FloatArray.alive(mood: Mood, since: Float, nowMs: Long) {
    val now = nowMs / 1_000f
    val slow = if (mood == Mood.Sleeps) 0.5f else 1f
    val breath = wave(now * 0.32f * slow)
    this[TALL.ordinal] += breath * if (mood == Mood.Sleeps) 0.035f else 0.014f
    this[TAIL_ROOT.ordinal] += wave(now * 0.21f) * 5f * slow
    this[TAIL_TIP.ordinal] += wave(now * 0.34f) * 14f * slow
    this[SCARF.ordinal] += wave(now * 0.27f) * 7f
    if (blinks(nowMs) && this[LIDS.ordinal] > 0.5f) this[LIDS.ordinal] = 0f
    when (mood) {
        is Mood.Dances -> dancing(now * 1_000f / mood.beatMs)
        is Mood.Tickled -> shaking(since, 26f)
        Mood.Cheers -> hopping(since)
        Mood.Slides -> this[TAIL_ROOT.ordinal] += wave(since * 1.4f) * 12f
        else -> Unit
    }
}

private fun FloatArray.dancing(beats: Float) {
    val sway = wave(beats / 2f)
    this[LEAN.ordinal] += sway * 11f
    this[HEAD.ordinal] -= sway * 13f
    this[LIFT.ordinal] += abs(wave(beats / 2f)) * 12f
    this[TALL.ordinal] -= (1f - abs(wave(beats / 2f))) * 0.07f
    this[LEFT_SHOULDER.ordinal] += sway * 34f
    this[RIGHT_SHOULDER.ordinal] -= sway * 34f
    this[TAIL_ROOT.ordinal] -= sway * 13f
}

private fun FloatArray.shaking(since: Float, by: Float) {
    val left = (1f - since / 1.3f).coerceIn(0f, 1f)
    this[LEAN.ordinal] += wave(since * 5.2f) * 0.3f * by * left
    this[LIFT.ordinal] += abs(wave(since * 2.6f)) * by * 0.4f * left
    this[TAIL_ROOT.ordinal] += wave(since * 3.4f) * by * left
}

private fun FloatArray.hopping(since: Float) {
    val hops = abs(wave(since * 1.25f)) * (1f - since / 2.6f).coerceIn(0f, 1f)
    this[LIFT.ordinal] += hops * 44f
    this[TALL.ordinal] += (hops - 0.4f) * 0.12f
}

internal fun blinks(nowMs: Long): Boolean {
    val window = nowMs / BLINK_WINDOW_MS
    val starts = (window * 7_919L + 1_301L).mod(BLINK_WINDOW_MS - 2 * BLINK_MS)
    val into = nowMs.mod(BLINK_WINDOW_MS) - starts
    val twice = window % 3L == 0L
    return into in 0 until BLINK_MS || twice && into - 2 * BLINK_MS in 0 until BLINK_MS
}

private fun wave(turns: Float): Float = sin(turns.mod(1f) * 2f * PI.toFloat())

private const val BLINK_WINDOW_MS = 3_700L
private const val BLINK_MS = 130L
private const val TO_THE_OTHER_SIDE = -136f
private const val OUT_OF_THE_WAY = 24f
private const val OVER_THE_TAIL = 116f

private val LISTENS = mapOf(
    HEAD to 13f, LEAN to 4f, RIGHT_EAR to -62f, LEFT_EAR to 10f, BROWS to 0.5f, JAW to 0.12f,
    RIGHT_SHOULDER to 126f, RIGHT_ELBOW to 28f, LOOK_X to 0.25f,
)
private val THINKS = mapOf(
    HEAD to -9f, LOOK_X to 0.5f, LOOK_Y to -0.8f, BROWS to 0.35f, CHEEK to 0.35f, JAW to 0.05f,
    RIGHT_SHOULDER to 30f, RIGHT_ELBOW to -128f, TAIL_TIP to 26f,
)
private val POINTS = mapOf(JAW to 0.6f, BROWS to 0.5f)
private val DANCES = mapOf(
    JAW to 0.8f,
    BROWS to 0.4f,
    LEFT_SHOULDER to 96f,
    LEFT_ELBOW to 30f,
    RIGHT_SHOULDER to 96f,
    RIGHT_ELBOW to 30f,
    TAIL_ROOT to 4f,
    TAIL_TIP to 8f,
)
private val JUGGLES = mapOf(
    HEAD to 5f,
    LOOK_X to 0.5f,
    LOOK_Y to -0.8f,
    BROWS to 0.5f,
    JAW to 0f,
    TONGUE to 1f,
    RIGHT_SHOULDER to 82f,
    RIGHT_ELBOW to 34f,
)
private val SLEEPS = mapOf(
    LIES to 1f, LIDS to 0f, HEAD to 14f, TALL to 0.8f, JAW to 0f, BROWS to 0.1f, RIGHT_EAR to 12f, LEFT_EAR to 14f,
    LEFT_SHOULDER to 82f, LEFT_ELBOW to -6f, RIGHT_SHOULDER to 74f, RIGHT_ELBOW to 6f, TAIL_ROOT to 20f,
    TAIL_MIDDLE to 30f, TAIL_TIP to 36f,
)
private val YAWNS = mapOf(
    LIDS to 0f, HEAD to -14f, LEAN to -7f, TALL to 1.07f, JAW to 1.15f, ROUND_MOUTH to 0.7f, BROWS to 0.8f,
    LEFT_SHOULDER to 112f, LEFT_ELBOW to 34f, RIGHT_SHOULDER to 112f, RIGHT_ELBOW to 34f,
)
private val CHEERS = mapOf(
    LIDS to 0f, JAW to 1f, BROWS to 0.6f, LEFT_SHOULDER to 106f, LEFT_ELBOW to 24f, RIGHT_SHOULDER to 106f,
    RIGHT_ELBOW to 24f, TAIL_ROOT to -6f, TAIL_TIP to 12f, RIGHT_EAR to -30f, SCARF to 24f,
)
private val CURIOUS = mapOf(
    HEAD to 19f,
    LEAN to 7f,
    LIDS to 1.12f,
    BROWS to 0.9f,
    CHEEK to 0.3f,
    JAW to 0.3f,
    RIGHT_EAR to -48f,
    TAIL_TIP to 34f,
)
private val SURPRISED = mapOf(
    LIFT to 68f, TALL to 0.86f, COILS to 1f, LIDS to 1.2f, BROWS to 1.2f, JAW to 0.8f, ROUND_MOUTH to 1f,
    RIGHT_EAR to -84f,
    LEFT_EAR to -14f, LEFT_SHOULDER to 102f, LEFT_ELBOW to 32f, RIGHT_SHOULDER to 102f, RIGHT_ELBOW to 32f,
    SCARF to 40f,
)
private val SLIDES = mapOf(
    LIES to 1f, JAW to 1f, BROWS to 0.6f, LOOK_X to 0.6f, LEFT_SHOULDER to 84f, LEFT_ELBOW to 4f,
    RIGHT_SHOULDER to 72f, RIGHT_ELBOW to 8f, SCARF to 46f, RIGHT_EAR to 18f,
)
private val LAUGHS = mapOf(LIDS to 0f, JAW to 1f, BROWS to 0.5f)
private val HOLDS_THE_TUMMY = LAUGHS + mapOf(
    LEFT_SHOULDER to 30f,
    LEFT_ELBOW to -104f,
    RIGHT_SHOULDER to 30f,
    RIGHT_ELBOW to -104f,
    LEAN to -9f,
)
private val GIGGLES = mapOf(
    Spot.BELLY to listOf(
        HOLDS_THE_TUMMY,
        LAUGHS + mapOf(
            LEAN to -16f,
            HEAD to -10f,
            LEFT_SHOULDER to 100f,
            LEFT_ELBOW to 26f,
            RIGHT_SHOULDER to 100f,
            RIGHT_ELBOW to 26f,
        ),
        HOLDS_THE_TUMMY + mapOf(TALL to 0.88f, HEAD to 14f),
    ),
    Spot.NOSE to listOf(
        mapOf(LIDS to 1.1f, LOOK_Y to 0.6f, JAW to 0.1f, BROWS to 0.8f, HEAD to -6f),
        LAUGHS + mapOf(HEAD to 16f, RIGHT_SHOULDER to 34f, RIGHT_ELBOW to -136f),
    ),
    Spot.TAIL to listOf(
        mapOf(
            LIDS to 1.15f,
            LOOK_X to 1f,
            LOOK_Y to 0.6f,
            BROWS to 1f,
            HEAD to 14f,
            TAIL_ROOT to -30f,
            TAIL_TIP to -46f,
        ),
        LAUGHS + mapOf(TAIL_ROOT to 4f, TAIL_TIP to 20f, LEAN to 10f),
    ),
    Spot.EARS to listOf(
        LAUGHS + mapOf(LEFT_EAR to 30f, RIGHT_EAR to -70f, HEAD to -12f),
        mapOf(CHEEK to 1f, HEAD to 12f, LEFT_EAR to -26f, RIGHT_EAR to 30f, JAW to 0.8f),
    ),
)
