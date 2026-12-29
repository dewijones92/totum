package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.download.KeptFacts
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.domain.percentOf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
public data class PhoneDecoder(val codec: String, val maxHeight: Int, val hardware: Boolean = false)

@Serializable
public data class HomeJobRequest(
    val item: BackupItem,
    val audioOnly: Boolean,
    val maxHeight: Int? = null,
    val decoders: List<PhoneDecoder> = emptyList(),
    val byHand: Boolean = false,
)

@Serializable
public enum class HomeJobState {
    @SerialName("waiting")
    WAITING,

    @SerialName("downloading")
    DOWNLOADING,

    @SerialName("done")
    DONE,

    @SerialName("failed")
    FAILED,
}

@Serializable
public data class HomeRetry(val attempt: Int, val of: Int, val atEpochMs: Long)

@Serializable
public data class HomeJob(
    val id: String,
    val item: BackupItem,
    val state: HomeJobState,
    val audioOnly: Boolean,
    val bytes: Long = 0,
    val totalBytes: Long? = null,
    val error: String? = null,
    val retry: HomeRetry? = null,
    val queuedAtEpochMs: Long? = null,
    val finishedAtEpochMs: Long? = null,
    val fileKey: String? = null,
    val height: Int? = null,
    /** Left out by a home server of before ADR 346, and passed over by a phone of before it. */
    val facts: KeptFacts? = null,
)

public val HomeJob.addedAtEpochMs: Long? get() = finishedAtEpochMs ?: queuedAtEpochMs

public val HomeJob.retrying: Boolean get() = retry != null

public val HomeJob.busy: Boolean get() = state == HomeJobState.WAITING || state == HomeJobState.DOWNLOADING

public fun HomeJob.transfer(): Transfer? = when (state) {
    HomeJobState.WAITING -> Transfer.waiting(TransferPlace.WEB, TransferPlace.PI)
    HomeJobState.DOWNLOADING -> Transfer.running(TransferPlace.WEB, TransferPlace.PI, percentOf(bytes, totalBytes))
    HomeJobState.FAILED -> Transfer.failed(TransferPlace.WEB, TransferPlace.PI, error)
    HomeJobState.DONE -> null
}

@Serializable
public enum class HomeSeverity {
    @SerialName("warning")
    WARNING,

    @SerialName("broken")
    BROKEN,
}

@Serializable
public data class HomeProblem(val key: String, val severity: HomeSeverity, val text: String)

@Serializable
public data class HomeJobs(
    val jobs: List<HomeJob>,
    val freeBytes: Long,
    val youTubeSignedIn: Boolean,
    val problems: List<HomeProblem> = emptyList(),
    val uploadLimitBytes: Long = 0,
    val youTubeOwner: String? = null,
    val piVersion: String? = null,
    val listNumber: String? = null,
    val changesSince: String? = null,
    val gone: List<String> = emptyList(),
    /** The number of the shared playlists, so that a device asks for them only when it is another. */
    val playlists: String? = null,
)

@Serializable
public data class AccountHandover(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long,
    val from: Requester? = null,
) {
    public companion object {
        public const val REFUSED_MARK: String = "🔒"
    }
}
