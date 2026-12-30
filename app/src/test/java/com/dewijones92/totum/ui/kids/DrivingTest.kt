package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.OnTheWay
import com.dewijones92.totum.kids.Ride
import com.dewijones92.totum.kids.Stop
import com.dewijones92.totum.kids.Voyage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingTest {
    private val ride = checkNotNull(Ride.of(Voyage(train = Stop.PATCH, rides = 0)))
    private val driving = Driving(ride, moves = false)
    private val travel = Travel(ride.long, farStandsAt = { driving.farStandsAt }) { driving.now.at }

    @Test
    fun `the far hills stop where they are while the train stands, and the near ones roll on`() {
        assertEquals(OnTheWay.SLEEPER, ride.meets.first().what)
        driving.touched()
        assertTrue(driving.stands)
        val before = travel.at(FAR)
        assertTrue(before > 0f)
        assertTrue(driving.holdsTheFar())
        assertEquals("the hills jump", before, travel.at(FAR), 0f)
        val near = travel.at(1f)
        repeat(4) { driving.touched() }
        assertEquals("the hills go on", before, travel.at(FAR), 0f)
        assertTrue(travel.at(1f) > near)
        assertFalse("they are held twice", driving.holdsTheFar())
    }

    @Test
    fun `a ride that begins on a slow device has them still from the start`() {
        assertTrue(driving.holdsTheFar())
        driving.touched()
        assertEquals(0f, travel.at(FAR), 0f)
    }

    @Test
    fun `they are not stopped while the train rolls`() {
        repeat(2) { driving.touched() }
        assertFalse(driving.stands)
        assertFalse(driving.holdsTheFar())
        assertFalse(travel.farStands)
    }
}
