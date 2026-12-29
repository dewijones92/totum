package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobsApi
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

enum class HomeAct { DELETE, CANCEL, RETRY }

interface HomeActNotices {
    fun notDone(act: HomeAct, titles: List<String>, refusal: String?) = Unit
}

internal class HomeActs(
    private val client: HomeJobsApi?,
    private val live: StateFlow<Map<MediaItemId, HomeJob>>,
    private val knowledge: StateFlow<PiKnowledge>,
    private val notices: HomeActNotices,
    private val scope: CoroutineScope,
    private val readAgain: suspend (String) -> Unit,
) {
    private val undone = mutableMapOf<HomeAct, LinkedHashSet<String>>()
    private val askedSinceItsCancel = ConcurrentHashMap.newKeySet<MediaItemId>()

    fun heardOf(id: MediaItemId): HomeJob? =
        live.value[id] ?: (knowledge.value as? PiKnowledge.Heard)?.jobs?.get(id)

    fun runningAmong(ids: Collection<MediaItemId>): List<MediaItemId> = ids.filter { live.value[it]?.busy == true }

    fun delete(id: MediaItemId) {
        val act = if (heardOf(id)?.busy == true) HomeAct.CANCEL else HomeAct.DELETE
        each(act, listOf(id)) { client?.cancel(it) }
    }

    fun retry(ids: Collection<MediaItemId>, oneOfMany: Boolean) =
        each(HomeAct.RETRY, ids) { client?.retry(it, oneOfMany) }

    private fun each(act: HomeAct, ids: Collection<MediaItemId>, call: suspend (String) -> HomeAnswer<Unit>?) {
        if (ids.none { heardOf(it) != null }) return
        val what = act.name.lowercase()
        scope.launch {
            val unread = ids.filter { it !in live.value }
            if (unread.isNotEmpty()) {
                readAgain("$what ${unread.joinToString { it.value }}, known only from the list as last heard")
            }
            var gone = false
            val answers = ids.mapNotNull { id ->
                val job = heardOf(id)
                if (job == null) {
                    Diag.log(TAG, "$what ${id.value}: it is no longer at home")
                    return@mapNotNull null
                }
                val answer = if (gone || id !in live.value) unreachable else call(id.value)
                gone = gone || (answer as? HomeAnswer.No)?.unreachable == true
                Diag.log(TAG, "$what ${id.value} at home: $answer")
                job to answer
            }
            if (answers.isEmpty()) return@launch
            tell(act, answers)
            readAgain("after $what")
        }
    }

    /** A wish by hand is newer than any cancel before it, also one that is still on its way to the Pi. */
    fun askedByHand(id: MediaItemId, phone: DownloadManager) {
        phone.forgetCancelled(listOf(id))
        askedSinceItsCancel += id
    }

    fun cancelRunning(ids: Collection<MediaItemId>, why: String, phone: DownloadManager) {
        val running = runningAmong(ids)
        val lastHeardRunning = ids.filter { it !in live.value && heardOf(it)?.busy == true }
        if (running.isEmpty() && lastHeardRunning.isEmpty()) {
            Diag.log(
                TAG,
                "dewidebug cancel at home ($why): none of ${ids.size} item(s) is running at home, nothing sent",
            )
            return
        }
        askedSinceItsCancel -= (running + lastHeardRunning).toSet()
        phone.rememberCancelled(running + lastHeardRunning)
        val runningWhenAsked = running.mapNotNull(::heardOf)
        scope.launch {
            phone.cancelsWritten()
            if (lastHeardRunning.isNotEmpty()) readAgain("cancel ($why), some known only from the list as last heard")
            val sent = (runningWhenAsked + runningAmong(lastHeardRunning).mapNotNull(::heardOf))
                .mapNotNull { job -> if (job.isStillCancelled(why)) job to client?.cancel(job.id) else null }
            val unsent = lastHeardRunning.filter { it !in live.value }.mapNotNull(::heardOf).map { it to unreachable }
            val tally = (sent + unsent).groupingBy { it.second.toString() }.eachCount()
            Diag.log(
                TAG,
                "dewidebug cancel at home ($why): ${sent.size} of ${ids.size} item(s) running at home; " +
                    tally.entries.joinToString { "${it.value}x ${it.key}" },
            )
            tell(HomeAct.CANCEL, sent + unsent)
            readAgain("after cancel ($why)")
        }
    }

    /** The memory of the cancel does not say it: the queue forgets that too, when the item leaves it. */
    private fun HomeJob.isStillCancelled(why: String): Boolean {
        val still = MediaItemId(id) !in askedSinceItsCancel
        if (!still) Diag.log(TAG, "dewidebug cancel at home ($why): $id was asked for again meanwhile, so it goes on")
        return still
    }

    private fun tell(act: HomeAct, answers: List<Pair<HomeJob, HomeAnswer<Unit>?>>) {
        val refused = answers.filter { (_, answer) -> answer is HomeAnswer.No }
        val titles = synchronized(undone) {
            if (answers.any { it.second is HomeAnswer.Ok }) undone.clear()
            if (refused.isEmpty()) return
            undone.getOrPut(act) { LinkedHashSet() }
                .apply { addAll(refused.map { (job, _) -> ItemShields.titleOf(job.item) }) }
                .toList()
        }
        val answer = refused.last().second as HomeAnswer.No
        Diag.warn(TAG, "dewidebug told that ${titles.size} ${act.name.lowercase()}(s) at home did not happen: $answer")
        notices.notDone(act, titles, answer.reason.takeUnless { answer.unreachable })
    }

    private companion object {
        val unreachable = HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
    }
}
