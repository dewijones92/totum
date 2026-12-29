package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class HomeJobListTest {

    private class Asked(val since: String?) {
        val answer = CompletableDeferred<HomeAnswer<HomeJobs>>()
    }

    private val asked = mutableListOf<Asked>()
    private val api = object : HomeJobsApi {
        override suspend fun jobs(since: String?) = Asked(since).also { asked += it }.answer.await()
        override suspend fun start(job: HomeJobRequest): HomeAnswer<String> = notAsked()
        override suspend fun cancel(id: String): HomeAnswer<Unit> = notAsked()
        override suspend fun retry(id: String, oneOfMany: Boolean): HomeAnswer<Unit> = notAsked()
        override suspend fun handOver(account: AccountHandover): HomeAnswer<Unit> = notAsked()
        override suspend fun forgetAccount(by: String?): HomeAnswer<Unit> = notAsked()
        override fun fileUrl(id: String): HttpUrl = notAsked()
        override suspend fun upload(
            item: BackupItem,
            audioOnly: Boolean,
            file: File,
            onSent: (Long, Long) -> Unit,
        ): HomeAnswer<Unit> = notAsked()

        private fun notAsked(): Nothing = error("only the list is asked for here")
    }
    private val list = HomeJobList(api)
    private val shown = mutableListOf<Map<String, Long>>()

    private fun job(id: String, bytes: Long = 0) = HomeJob(
        id,
        BackupItem(id, "src", id, contentKind = "STANDARD", playbackType = "VIDEO"),
        HomeJobState.DOWNLOADING,
        audioOnly = false,
        bytes = bytes,
    )

    private fun whole(number: String?, vararg jobs: HomeJob) =
        HomeAnswer.Ok(HomeJobs(jobs.toList(), 1, true, listNumber = number))

    private fun changes(from: String, number: String, vararg jobs: HomeJob, gone: List<String> = emptyList()) =
        HomeAnswer.Ok(HomeJobs(jobs.toList(), 1, true, listNumber = number, changesSince = from, gone = gone))

    private fun TestScope.ask() = backgroundScope.async {
        list.read { jobs -> shown += jobs.jobs.associate { it.id to it.bytes } }
    }.also { runCurrent() }

    private fun TestScope.answered(index: Int, answer: HomeAnswer<HomeJobs>) {
        asked[index].answer.complete(answer)
        runCurrent()
    }

    @Test
    fun `the first ask holds nothing, and the next one names the number it was given`() = runTest {
        ask()
        answered(0, whole("a.4", job("one")))
        ask()

        assertEquals(listOf("", "a.4"), asked.map { it.since })
    }

    @Test
    fun `changes are put into the list held here`() = runTest {
        ask()
        answered(0, whole("a.1", job("one"), job("two"), job("three")))
        ask()
        answered(1, changes("a.1", "a.2", job("two", bytes = 9), job("four"), gone = listOf("one")))

        assertEquals(mapOf("two" to 9L, "three" to 0L, "four" to 0L), shown.last())
    }

    @Test
    fun `the jobs stand in the order the Pi has them, where a changed one is the last`() = runTest {
        ask()
        answered(0, whole("a.1", job("one"), job("two"), job("three")))
        ask()
        answered(1, changes("a.1", "a.2", job("one", bytes = 9), job("four")))

        assertEquals(listOf("two", "three", "one", "four"), shown.last().keys.toList())
    }

    @Test
    fun `changes that land after a newer whole list never replace it`() = runTest {
        ask()
        answered(0, whole("a.1", job("one", bytes = 1)))
        ask()
        ask()
        answered(2, whole("a.3", job("one", bytes = 30)))
        val late = shown.size
        answered(1, changes("a.1", "a.2", job("one", bytes = 20), job("two")))

        assertEquals("the late answer was shown", late, shown.size)
        assertEquals(mapOf("one" to 30L), shown.last())
    }

    @Test
    fun `a late answer says there is nothing new to show, which is not a failure`() = runTest {
        ask()
        val early = ask()
        answered(0, whole("a.5", job("one")))
        answered(1, whole("a.4"))

        assertNull((early.await() as HomeAnswer.Ok).value)
        assertEquals(listOf(mapOf("one" to 0L)), shown)
    }

    @Test
    fun `two answers from one number join the list whichever lands first`() = runTest {
        ask()
        answered(0, whole("a.1", job("one")))
        ask()
        ask()
        answered(1, changes("a.1", "a.2", job("two")))
        answered(2, changes("a.1", "a.3", job("two"), job("three")))

        assertEquals(setOf("one", "two", "three"), shown.last().keys)
    }

    @Test
    fun `a Pi that restarted sends a whole list and its lower number is no older`() = runTest {
        ask()
        answered(0, whole("a.90", job("one"), job("two")))
        ask()
        answered(1, whole("b.1", job("one")))

        assertEquals(setOf("one"), shown.last().keys)
        ask()
        assertEquals("b.1", asked.last().since)
    }

    @Test
    fun `an answer from before the restart that lands after it is not shown`() = runTest {
        ask()
        ask()
        answered(1, whole("b.1", job("new")))
        answered(0, whole("a.90", job("old")))

        assertEquals(setOf("new"), shown.last().keys)
    }

    @Test
    fun `changes that do not join are thrown away and the whole list is asked for once`() = runTest {
        ask()
        answered(0, whole("a.1", job("one")))
        val read = ask()
        answered(1, changes("a.5", "a.6", job("six")))

        assertEquals("", asked[2].since)
        answered(2, whole("a.6", job("one"), job("five"), job("six")))
        assertEquals(setOf("one", "five", "six"), shown.last().keys)
        assertEquals(HomeAnswer.Ok(Unit), read.await())
        assertEquals(3, asked.size)
    }

    @Test
    fun `a Pi that keeps sending changes that do not join is an answer that made no sense`() = runTest {
        val read = ask()
        answered(0, changes("a.5", "a.6", job("six")))
        answered(1, changes("a.5", "a.6", job("six")))

        assertEquals(HomeAnswer.No(HomePiCall.MADE_NO_SENSE), read.await())
        assertEquals("it asked for ever", 2, asked.size)
        assertEquals(emptyList<Map<String, Long>>(), shown)
    }

    @Test
    fun `an older Pi that knows no numbers is read whole each time, the later ask winning`() = runTest {
        ask()
        answered(0, whole(null, job("one")))
        ask()
        ask()
        assertEquals(listOf("", "", ""), asked.map { it.since })
        answered(2, whole(null, job("three")))
        answered(1, whole(null, job("two")))

        assertEquals(listOf(setOf("one"), setOf("three")), shown.map { it.keys })
    }

    @Test
    fun `no answer changes nothing`() = runTest {
        ask()
        answered(0, whole("a.1", job("one")))
        val no = ask()
        answered(1, HomeAnswer.No("away", unreachable = true))
        ask()

        assertEquals(HomeAnswer.No("away", unreachable = true), no.await())
        assertEquals("a.1", asked.last().since)
        assertEquals(1, shown.size)
    }
}
