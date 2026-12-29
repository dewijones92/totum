package com.dewijones92.totum.doors

import com.dewijones92.totum.clock.TimerNews
import org.junit.Assert.assertEquals
import org.junit.Test

class DoorSwitchesTest {
    private val ports = object : DoorPorts {
        var kept = DoorChoices()
        val open = mutableMapOf<Entrance, Boolean>()
        val told = mutableListOf<TimerNews>()

        override fun load() = kept

        override fun save(choices: DoorChoices) {
            kept = choices
        }

        override fun set(entrance: Entrance, open: Boolean) {
            this.open[entrance] = open
        }

        override fun announce(news: TimerNews) {
            told += news
        }
    }
    private val news = TimerNews(started = true, lengthMs = 60_000)

    @Test
    fun `a choice is kept and Android opens and shuts the entrance with it`() {
        val switches = DoorSwitches(ports)
        switches.choose(DoorChoices(timers = false, steering = true), "a test")
        assertEquals(mapOf(Entrance.TIMERS to false, Entrance.STEERING to true), ports.open)
        assertEquals(DoorChoices(timers = false, steering = true), DoorSwitches(ports).choices.value)
    }

    @Test
    fun `others hear of a timer only once that is switched on`() {
        val switches = DoorSwitches(ports)
        switches.tellOthers(news)
        assertEquals(emptyList<TimerNews>(), ports.told)
        switches.choose(DoorChoices(timerNews = true), "a test")
        switches.tellOthers(news)
        assertEquals(listOf(news), ports.told)
    }
}
