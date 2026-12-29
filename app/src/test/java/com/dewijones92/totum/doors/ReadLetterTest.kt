package com.dewijones92.totum.doors

import android.app.SearchManager
import android.content.Intent
import android.provider.AlarmClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime
import java.util.Calendar

class ReadLetterTest {
    private fun read(door: AppDoor, vararg held: Pair<String, Any>) =
        door.read(Letter(door.knock, null, held.toMap()))

    private fun timer(length: Any) = read(AppDoor.SET_TIMER, AlarmClock.EXTRA_LENGTH to length)

    @Test
    fun `a timer of a second to a day is started, and nothing shorter, longer or without a number`() {
        assertEquals(Read.Understood(Knock.StartTimer(1_000, "", quietly = false)), timer(1))
        assertEquals(Read.Understood(Knock.StartTimer(86_400_000, "", quietly = false)), timer(86_400))
        assertEquals(Read.Understood(Knock.StartTimer(90_000, "", quietly = false)), timer("90"))
        listOf(0, -5, 86_401, Long.MAX_VALUE, "soon", 2.5, true).forEach {
            assertEquals("$it", Read.NotUnderstood(Wrong.LENGTH), timer(it))
        }
    }

    @Test
    fun `a timer without a length is only filled in`() {
        val read = read(AppDoor.SET_TIMER, AlarmClock.EXTRA_MESSAGE to "Tea", AlarmClock.EXTRA_SKIP_UI to true)
        assertEquals(Read.Understood(Knock.FillTimer(null, "Tea")), read)
    }

    @Test
    fun `a name is one line of sixty letters at most`() {
        val name = "Soup\n\tand\u0000 bread " + "a".repeat(5_000)
        val read = read(AppDoor.SET_TIMER, AlarmClock.EXTRA_LENGTH to 60, AlarmClock.EXTRA_MESSAGE to name)
        val knock = (read as Read.Understood).knock as Knock.StartTimer
        assertEquals("Soup and bread " + "a".repeat(45), knock.name)
    }

    @Test
    fun `skip the page is heard`() {
        val read = read(AppDoor.SET_TIMER, AlarmClock.EXTRA_LENGTH to 60, AlarmClock.EXTRA_SKIP_UI to true)
        assertEquals(Read.Understood(Knock.StartTimer(60_000, "", quietly = true)), read)
    }

    @Test
    fun `a link fills a timer in and never starts one`() {
        fun link(length: String) = AppDoor.TIMER_LINK.read(
            Letter(Intent.ACTION_VIEW, "totum://timer", mapOf("length" to length, "name" to "Eggs")),
        )
        assertEquals(Read.Understood(Knock.FillTimer(1_200_000, "Eggs")), link("20m"))
        assertEquals(Read.Understood(Knock.FillTimer(5_400_000, "Eggs")), link("1h30m"))
        assertEquals(Read.NotUnderstood(Wrong.LENGTH), link("25h"))
        assertEquals(Read.NotUnderstood(Wrong.LENGTH), link("a while"))
    }

    @Test
    fun `lengths in words`() {
        assertEquals(45L, secondsIn("45s"))
        assertEquals(45L, secondsIn("45"))
        assertEquals(3_723L, secondsIn("1h2m3s"))
        assertEquals(7_200L, secondsIn(" 2H "))
        listOf("", "m", "3 m", "-5m", "1.5h", "99999999999999999999").forEach { assertNull(it, secondsIn(it)) }
    }

    @Test
    fun `an alarm takes a real time and real days`() {
        val monday = arrayListOf(Calendar.MONDAY, Calendar.SUNDAY, 0, 8, 99)
        assertEquals(
            Read.Understood(Knock.FillAlarm(LocalTime.of(7, 5), setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), "Up")),
            read(
                AppDoor.SET_ALARM,
                AlarmClock.EXTRA_HOUR to 7,
                AlarmClock.EXTRA_MINUTES to 5,
                AlarmClock.EXTRA_DAYS to monday,
                AlarmClock.EXTRA_MESSAGE to "Up",
            ),
        )
        assertEquals(
            Read.Understood(Knock.FillAlarm(LocalTime.of(23, 0), emptySet(), "")),
            read(AppDoor.SET_ALARM, AlarmClock.EXTRA_HOUR to 23),
        )
        assertEquals(Read.Understood(Knock.FillAlarm(null, emptySet(), "")), read(AppDoor.SET_ALARM))
        assertEquals(Read.NotUnderstood(Wrong.TIME), read(AppDoor.SET_ALARM, AlarmClock.EXTRA_HOUR to 24))
        assertEquals(
            Read.NotUnderstood(Wrong.TIME),
            read(AppDoor.SET_ALARM, AlarmClock.EXTRA_HOUR to 7, AlarmClock.EXTRA_MINUTES to 60),
        )
    }

    @Test
    fun `the sleep timer takes one to 240 minutes`() {
        assertEquals(Read.Understood(Knock.SleepIn(1)), read(AppDoor.SLEEP_TIMER, MINUTES to 1))
        assertEquals(Read.Understood(Knock.SleepIn(240)), read(AppDoor.SLEEP_TIMER, MINUTES to "240"))
        listOf(0, 241, -1, "x").forEach {
            assertEquals("$it", Read.NotUnderstood(Wrong.MINUTES), read(AppDoor.SLEEP_TIMER, MINUTES to it))
        }
        assertEquals(Read.NotUnderstood(Wrong.MINUTES), read(AppDoor.SLEEP_TIMER))
    }

    @Test
    fun `only a link to a video goes into the queue or the downloads`() {
        val video = "https://www.youtube.com/watch?v=trainVideo1"
        listOf(AppDoor.ADD_TO_QUEUE, AppDoor.DOWNLOAD).forEach { door ->
            val knock = (read(door, Intent.EXTRA_TEXT to "Look: $video&si=abc") as Read.Understood).knock
            val taken = if (knock is Knock.AddToQueue) knock.video else (knock as Knock.Download).video
            assertEquals(video, taken.value)
            listOf("file:///data/secret", "http://192.0.2.1/admin", "content://x/y", "hello", "").forEach {
                assertEquals("$door $it", Read.NotUnderstood(Wrong.LINK), read(door, Intent.EXTRA_TEXT to it))
            }
            assertEquals(Read.NotUnderstood(Wrong.LINK), read(door))
        }
    }

    @Test
    fun `words to look for are one line, and may be none`() {
        assertEquals(
            Read.Understood(Knock.PlayFromSearch("slow piano")),
            read(AppDoor.PLAY_FROM_SEARCH, SearchManager.QUERY to " slow\npiano "),
        )
        assertEquals(Read.Understood(Knock.PlayFromSearch("")), read(AppDoor.PLAY_FROM_SEARCH))
    }
}
