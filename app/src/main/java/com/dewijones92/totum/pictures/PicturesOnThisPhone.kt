package com.dewijones92.totum.pictures

import android.content.Context
import coil3.SingletonImageLoader
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.SavedPictureFiles
import com.dewijones92.totum.data.network.LinkHealth
import com.dewijones92.totum.data.network.NetworkHealth
import com.dewijones92.totum.data.pictures.HttpPictureSource
import com.dewijones92.totum.data.pictures.NeededPicture
import com.dewijones92.totum.data.pictures.PictureKeeper
import com.dewijones92.totum.data.pictures.PictureNetwork
import com.dewijones92.totum.data.pictures.SavedPictures
import com.dewijones92.totum.data.pictures.neededPictures
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.mobiledata.MobileDataState
import com.dewijones92.totum.mobiledata.reachedLimit
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.ui.common.homeServerImageClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class PicturesOnThisPhone(
    private val context: Context,
    private val scope: CoroutineScope,
    private val health: NetworkHealth,
    private val needs: Flow<List<NeededPicture>>,
    private val network: Flow<PictureNetwork>,
    holdOff: () -> String?,
) {
    val client: OkHttpClient by lazy { homeServerImageClient() }
    val loads = PictureLoads()

    private val dir = File(context.noBackupFilesDir, "saved-pictures")
    val saved = SavedPictures(dir)

    private val keeper = PictureKeeper(
        store = saved,
        source = HttpPictureSource({ client.newBuilder().callTimeout(FETCH_SECONDS, TimeUnit.SECONDS).build() }),
        failuresFile = File(dir, "failed-links.tsv"),
        prepared = ::pictureReadyToSave,
        alreadyHeld = { url -> fromTheImageCache(context, url) },
        holdOff = holdOff,
        meteredNow = { health.now().metered },
        drawn = loads::summary,
    )

    fun link(): LinkHealth = health.now()

    fun start() {
        SavedPictureFiles.use { url ->
            saved.find(url)?.takeIf { it.sameLink || !link().online || link().weak }?.file
        }
        PictureRetries.use(networkBack(), loads::triedAgain)
        scope.launch(Dispatchers.IO) {
            delay(START_AFTER_MS)
            keepUp()
        }
    }

    suspend fun awaitSettled() = keeper.awaitSettled()

    fun diagnostics(): Map<String, String> = keeper.diagnostics() + loads.diagnostics()

    @Suppress("TooGenericExceptionCaught")
    private suspend fun keepUp() {
        while (true) {
            try {
                keeper.keepUp(needs, network)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Diag.warn("download", "dewidebug saved pictures: the keeper stopped; it starts again later", failure)
            }
            delay(START_AGAIN_MS)
        }
    }

    private fun networkBack(): Flow<Unit> = health.changes()
        .improvements()
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = WATCH_ON_MS))

    private companion object {
        const val FETCH_SECONDS = 60L
        const val START_AFTER_MS = 5_000L
        const val START_AGAIN_MS = 10 * 60_000L
        const val WATCH_ON_MS = 5_000L
    }
}

internal fun picturesOnThisPhone(c: AppContainer, context: Context, scope: CoroutineScope) = PicturesOnThisPhone(
    context = context,
    scope = scope,
    health = c.networkHealth,
    needs = needsOf(c),
    network = networkOf(c),
    holdOff = { reasonToHoldOff(c.playbackController.state.value, c.freeDownloadSpaceBytes()) },
)

private fun needsOf(c: AppContainer): Flow<List<NeededPicture>> = combine(
    c.lockingDownloads.observeDownloaded(),
    c.playbackQueue.state,
    c.sourceArtwork.onStart { emit(emptyMap()) },
) { downloaded, queue, artwork ->
    neededPictures(downloaded, queue, artwork)
}.conflate().distinctUntilChanged().flowOn(Dispatchers.Default)

private fun networkOf(c: AppContainer): Flow<PictureNetwork> = combine(
    c.networkHealth.changes(),
    c.appPreferences.settings,
    c.mobileData.state,
) { link, settings, used ->
    PictureNetwork(
        online = link.online,
        metered = link.metered,
        mobileAllowed = picturesMayUseMobileData(settings, used),
    )
}.distinctUntilChanged()

internal fun picturesMayUseMobileData(settings: AppPreferences.Settings, used: MobileDataState): Boolean =
    !settings.autoDownloadWifiOnly && !used.reachedLimit(settings.dataLimitMb)

internal fun reasonToHoldOff(player: PlaybackState?, freeBytes: Long?): String? = when {
    player != null && player.isBuffering && player.wantsToPlay -> "the player is buffering"
    freeBytes != null && freeBytes < LEAST_FREE_BYTES -> "the phone is nearly full"
    else -> null
}

internal fun fromTheImageCache(context: Context, url: String): ByteArray? {
    val cache = SingletonImageLoader.get(context).diskCache ?: return null
    return try {
        cache.openSnapshot(url)?.use { held ->
            val status = cache.fileSystem.read(held.metadata) { readUtf8Line() }?.toIntOrNull()
            if (status in FIRST_GOOD..LAST_GOOD) cache.fileSystem.read(held.data) { readByteArray() } else null
        }
    } catch (failure: IOException) {
        Diag.warn("download", "dewidebug saved pictures: a cached picture could not be read", failure)
        null
    }
}

private const val LEAST_FREE_BYTES = 200L * 1024 * 1024
private const val FIRST_GOOD = 200
private const val LAST_GOOD = 299
