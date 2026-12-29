package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.AccountHandover
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobRequest
import com.dewijones92.totum.data.home.HomeJobs
import com.dewijones92.totum.data.home.HomeJobsApi
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.home.HomeProblem
import java.io.File

internal class FakeHomeApi : HomeJobsApi {
    val started = mutableListOf<HomeJobRequest>()
    val handedOver = mutableListOf<AccountHandover>()
    var listed: List<HomeJob> = emptyList()
    var refuse: String? = null
    var freeBytes = 1L
    var uploadLimit = 0L
    var problems: List<HomeProblem> = emptyList()
    var piVersion: String? = null
    var away = false
    var loseNextAnswer = false
    val piJobs = linkedMapOf<String, HomeJobRequest>()
    private fun gone(): HomeAnswer.No = HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
    override suspend fun start(job: HomeJobRequest): HomeAnswer<String> {
        if (away) return gone()
        started += job
        refuse?.let { return HomeAnswer.No(it) }
        piJobs.putIfAbsent(job.item.itemId, job)
        jobsRefusalAfterAStart?.let { jobsRefusal = it }
        if (loseNextAnswer) {
            loseNextAnswer = false
            return gone()
        }
        return HomeAnswer.Ok(job.item.itemId)
    }
    var jobsAsked = 0
    var jobsRefusal: HomeAnswer.No? = null
    var jobsRefusalAfterAStart: HomeAnswer.No? = null
    override suspend fun jobs(since: String?): HomeAnswer<HomeJobs> {
        jobsAsked++
        jobsRefusal?.let { return it }
        return if (away) {
            gone()
        } else {
            HomeAnswer.Ok(
                HomeJobs(listed, freeBytes, true, problems, piVersion = piVersion, uploadLimitBytes = uploadLimit),
            )
        }
    }
    val cancelled = mutableListOf<String>()
    override suspend fun cancel(id: String): HomeAnswer<Unit> {
        if (away) return gone()
        cancelled += id
        return HomeAnswer.Ok(Unit)
    }
    val retryAsked = mutableListOf<String>()
    val retriedAsOneOfMany = mutableListOf<Boolean>()
    override suspend fun retry(id: String, oneOfMany: Boolean): HomeAnswer<Unit> {
        retryAsked += id
        retriedAsOneOfMany += oneOfMany
        return if (away) gone() else HomeAnswer.Ok(Unit)
    }
    var refuseHandover: String? = null
    override suspend fun handOver(account: AccountHandover): HomeAnswer<Unit> {
        if (away) return gone()
        handedOver += account
        return refuseHandover?.let { HomeAnswer.No(it) } ?: HomeAnswer.Ok(Unit)
    }
    val forgotBy = mutableListOf<String?>()
    override suspend fun forgetAccount(by: String?): HomeAnswer<Unit> {
        forgotBy += by
        return HomeAnswer.Ok(Unit)
    }
    override fun fileUrl(id: String) = HttpUrl.of("https://home.test/fetch/files/$id")
    val uploaded = mutableListOf<String>()
    var refuseUpload: String? = null
    override suspend fun upload(
        item: BackupItem,
        audioOnly: Boolean,
        file: File,
        onSent: (sent: Long, total: Long) -> Unit,
    ): HomeAnswer<Unit> {
        onSent(file.length(), file.length())
        uploaded += item.itemId
        return refuseUpload?.let { HomeAnswer.No(it) } ?: HomeAnswer.Ok(Unit)
    }
}
