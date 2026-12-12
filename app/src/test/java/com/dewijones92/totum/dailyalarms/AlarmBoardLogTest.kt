package com.dewijones92.totum.dailyalarms

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmBoardLogTest {

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val now: Instant = ZonedDateTime.of(monday.atTime(14, 0), zone).toInstant()
    private val lines = mutableListOf<String>()

    @After
    fun silence() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    private fun boardFor(label: String, at: LocalTime): AlarmBoard {
        val alarm = DailyAlarm(id = "log-test-$label", label = label, enabled = true, defaultTime = at)
        return alarmBoard(listOf(alarm), mapOf(alarm.id to DayState.Set(monday, at)), now, zone)
    }

    private fun logged(block: () -> Unit): List<String> {
        Diag.sink = Diag.Sink { _, _, message, _ ->
            if (message.startsWith("dewidebug dailyalarm board heading=")) lines += message
        }
        block()
        return lines.toList()
    }

    @Test
    fun `the same board is logged once and a changed board is logged again`() {
        val first = boardFor("Gym bag", LocalTime.of(18, 0))
        val moved = boardFor("Gym bag", LocalTime.of(18, 30))

        val said = logged {
            AlarmBoardService.logBoard(first)
            AlarmBoardService.logBoard(first)
            AlarmBoardService.logBoard(moved)
            AlarmBoardService.logBoard(moved)
        }

        assertEquals(said.toString(), 2, said.size)
        assertEquals(true, "Gym bag 18:00" in said[0])
        assertEquals(true, "Gym bag 18:30" in said[1])
    }
}
