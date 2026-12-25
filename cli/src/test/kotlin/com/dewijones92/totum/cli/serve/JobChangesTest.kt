package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class JobChangesTest {

    private var jobs = emptyList<HomeJob>()

    private fun job(id: String, bytes: Long = 0) = HomeJob(
        id,
        BackupItem(id, "src", id, contentKind = "STANDARD", playbackType = "VIDEO"),
        HomeJobState.DOWNLOADING,
        audioOnly = false,
        bytes = bytes,
    )

    private fun JobChanges.ask(held: String?) = runBlocking { since(held) { jobs } }

    @Test
    fun `an app that names no number gets the plain whole list, as before`() {
        jobs = listOf(job("one"), job("two"))

        val part = JobChanges().ask(null)

        assertEquals(jobs, part.jobs)
        assertNull(part.number)
        assertNull(part.changesSince)
    }

    @Test
    fun `a phone that holds the list gets nothing when nothing changed, and only what did when something has`() {
        val changes = JobChanges(list = "a")
        jobs = listOf(job("one"), job("two"), job("three"))
        val first = changes.ask("")
        assertEquals(jobs, first.jobs)
        assertNull(first.changesSince)

        val quiet = changes.ask(first.number)
        assertEquals(first.number, quiet.number)
        assertEquals(first.number, quiet.changesSince)
        assertTrue(quiet.jobs.isEmpty() && quiet.gone.isEmpty())

        jobs = listOf(job("three"), job("two", bytes = 5))
        val moved = changes.ask(first.number)
        assertEquals(listOf(job("two", bytes = 5)), moved.jobs)
        assertEquals(listOf("one"), moved.gone)
        assertEquals("health is judged on everything", jobs, moved.all)
    }

    @Test
    fun `a running job that the Pi puts last is sent alone, and one changed in its place brings those after it`() {
        val changes = JobChanges()
        jobs = listOf(job("one"), job("two"), job("three"))
        val first = changes.ask("").number

        jobs = listOf(job("one"), job("three"), job("two", bytes = 5))
        val running = changes.ask(first)
        assertEquals(listOf("two"), running.jobs.map { it.id })

        jobs = listOf(job("one"), job("three", bytes = 7), job("two", bytes = 5))
        assertEquals(listOf("three", "two"), changes.ask(running.number).jobs.map { it.id })
    }

    @Test
    fun `jobs that only changed places are a change`() {
        val changes = JobChanges()
        jobs = listOf(job("one"), job("two"), job("three"))
        val number = changes.ask("").number
        jobs = listOf(job("one"), job("three"), job("two"))

        assertEquals(listOf("two"), changes.ask(number).jobs.map { it.id })
    }

    @Test
    fun `a number from another run, from the future or that is no number gets the whole list`() {
        val changes = JobChanges(list = "a")
        jobs = listOf(job("one"))
        changes.ask("")

        listOf("b.1", "a.99", "a.-1", "nonsense").forEach { held ->
            val part = changes.ask(held)
            assertNull(held, part.changesSince)
            assertEquals(held, jobs, part.jobs)
            assertEquals(held, "a.1", part.number)
        }
    }

    @Test
    fun `a phone away for longer than the leavers are remembered gets the whole list`() {
        val changes = JobChanges(goneKept = 2)
        jobs = (1..5).map { job("$it") }
        val away = changes.ask("").number
        var lately = away
        repeat(3) {
            lately = changes.ask("").number
            jobs = jobs.drop(1)
        }

        assertNull("it would never hear that a job left", changes.ask(away).changesSince)
        assertEquals(listOf("3"), changes.ask(lately).gone)
    }

    @Test
    fun `phones that ask at their own times always hold what the Pi holds, in its order`() {
        val random = Random(20_261_225)
        val changes = JobChanges(goneKept = 4)
        val phones = List(3) { Phone() }
        repeat(2_000) {
            repeat(random.nextInt(3)) { jobs = edited(random) }
            val phone = phones[random.nextInt(phones.size)]
            phone.hear(changes.ask(phone.number.orEmpty()))
            assertEquals("step $it", jobs, phone.held.values.toList())
        }
        assertTrue("every answer was whole, so nothing was tried", phones.all { it.parts > 100 })
    }

    private fun edited(random: Random): List<HomeJob> {
        val id = "job${random.nextInt(8)}"
        val changed = job(id, bytes = random.nextLong(4))
        return when (random.nextInt(6)) {
            0, 1 -> jobs.filter { it.id != id }
            2 -> jobs.map { if (it.id == id) changed else it }
            3 -> jobs.shuffled(random)
            else -> jobs.filter { it.id != id } + changed
        }
    }

    private class Phone {
        var number: String? = null
        var held = emptyMap<String, HomeJob>()
        var parts = 0

        fun hear(part: JobChanges.Part) {
            val changed = part.jobs.associateBy { it.id }
            if (part.changesSince != null) parts++
            held = if (part.changesSince == null) changed else held - part.gone.toSet() - changed.keys + changed
            number = part.number
        }
    }
}
