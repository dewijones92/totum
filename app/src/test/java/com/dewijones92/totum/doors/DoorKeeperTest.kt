package com.dewijones92.totum.doors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DoorKeeperTest {
    private var now = 0L
    private val keeper = DoorKeeper { now }
    private val allOn = DoorChoices(timers = true, steering = true)

    private fun knock(
        door: AppDoor,
        choices: DoorChoices = allOn,
        kidLocked: Boolean = false,
        entrance: String? = "com.dewijones92.totum.doors.${door.entrance.entry}",
    ) = keeper.turnsAway(door, entrance, kidLocked, choices)

    private val steering = AppDoor.entries.filter { it.level == DoorLevel.STEERS }

    @Test
    fun `nobody steers until the switch is on, and it is off at first`() {
        steering.forEach { assertEquals(TurnedAway.SWITCHED_OFF, knock(it, DoorChoices())) }
        steering.forEach { assertNull(it.name, knock(it)) }
    }

    @Test
    fun `everything that steers comes by the one entrance that the switch closes`() {
        assertEquals(steering, AppDoor.entries.filter { it.entrance == Entrance.STEERING })
    }

    @Test
    fun `timers are answered at first, and not once their switch is off`() {
        assertNull(knock(AppDoor.SET_TIMER, DoorChoices()))
        assertEquals(TurnedAway.SWITCHED_OFF, knock(AppDoor.SET_TIMER, DoorChoices(timers = false)))
        assertNull(knock(AppDoor.SHOW_TIMERS, DoorChoices(timers = false)))
    }

    @Test
    fun `an entrance without the right rule is no way around it`() {
        val open = "com.dewijones92.totum.doors.${Entrance.OPEN.entry}"
        (steering + AppDoor.SET_TIMER + AppDoor.SET_ALARM).forEach {
            now += 60_000
            assertEquals(it.name, TurnedAway.WRONG_ENTRANCE, knock(it, entrance = open))
        }
        now += 60_000
        assertEquals(TurnedAway.WRONG_ENTRANCE, knock(AppDoor.PLAY, entrance = null))
    }

    @Test
    fun `the kid lock shuts every door`() {
        AppDoor.entries.forEach { door ->
            now += 60_000
            assertEquals(door.name, TurnedAway.KID_LOCK, knock(door, kidLocked = true))
        }
    }

    @Test
    fun `ten knocks a minute on one door, and then it opens again`() {
        repeat(DoorKeeper.MOST_FOR_A_DOOR) { assertNull(knock(AppDoor.PLAY)) }
        assertEquals(TurnedAway.TOO_MANY, knock(AppDoor.PLAY))
        assertNull(knock(AppDoor.PAUSE))
        now = 59_999
        assertEquals(TurnedAway.DROPPED, knock(AppDoor.PLAY))
        now = 60_000
        assertNull(knock(AppDoor.PLAY))
        assertEquals(2, keeper.droppedSoFar)
    }

    @Test
    fun `thirty knocks a minute on all doors together`() {
        val doors = AppDoor.entries.take(4)
        repeat(DoorKeeper.MOST_FOR_ALL) { assertNull(knock(doors[it % doors.size])) }
        assertEquals(TurnedAway.TOO_MANY, knock(AppDoor.entries.last()))
    }

    @Test
    fun `a thousand wrong knocks are dropped but for a few, and use up nobody's turn`() {
        val open = "com.dewijones92.totum.doors.${Entrance.OPEN.entry}"
        val wrong = List(500) {
            listOf(knock(AppDoor.PLAY, entrance = open), keeper.turnsAway(null, open, kidLocked = false, allOn))
        }.flatten()
        assertEquals(TurnedAway.TOO_MANY, wrong[DoorKeeper.MOST_STRAYS])
        assertEquals(1_000 - DoorKeeper.MOST_STRAYS - 1, wrong.count { it == TurnedAway.DROPPED })
        assertEquals(1_000 - DoorKeeper.MOST_STRAYS, keeper.droppedSoFar)
        repeat(DoorKeeper.MOST_FOR_A_DOOR) { assertNull(knock(AppDoor.PLAY)) }
        now = 60_000
        assertEquals(TurnedAway.WRONG_ENTRANCE, knock(AppDoor.PLAY, entrance = open))
        assertEquals(TurnedAway.NO_DOOR, keeper.turnsAway(null, open, kidLocked = false, allOn))
    }

    @Test
    fun `each knock belongs to one door`() {
        AppDoor.entries.forEach { door ->
            val found = if (door.isLink) AppDoor.knockedOn("any", door.knock) else AppDoor.knockedOn(door.knock, null)
            assertEquals(door, found)
        }
        assertNull(AppDoor.knockedOn("com.dewijones92.totum.action.DELETE", null))
        assertNull(AppDoor.knockedOn(null, "totum://settings"))
    }
}
