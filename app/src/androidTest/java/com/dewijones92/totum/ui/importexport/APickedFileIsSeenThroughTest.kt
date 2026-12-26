package com.dewijones92.totum.ui.importexport

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupCodec
import com.dewijones92.totum.data.backup.BackupReadResult
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.theme.TotumTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.onStart
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class APickedFileIsSeenThroughTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val gate = CompletableDeferred<Unit>()
    private val picked = File(context.cacheDir, "picked-file-test")
    private val told = mutableListOf<String>()
    private var onPage by mutableStateOf(true)

    private val playlists = InMemoryLocalPlaylistStore()
    private val slowPlaylists = object : LocalPlaylistStore by playlists {
        override fun observePlaylists() = playlists.observePlaylists().onStart { gate.await() }
    }
    private val podcasts = FakePodcastRepository()
    private val slowPodcasts = object : PodcastRepository by podcasts {
        override fun observeSubscriptions() = podcasts.observeSubscriptions().onStart { gate.await() }
    }
    private val container = FakeAppContainer(
        podcastRepository = slowPodcasts,
        backupService = BackupService(
            subscriptions = InMemorySubscriptionStore(),
            playlists = slowPlaylists,
            queueStore = InMemoryQueueStore(),
            progress = InMemoryPlaybackProgressStore(),
            settings = object : BackupService.BackupSettings {
                override fun export() = emptyMap<String, String>()
                override fun restore(values: Map<String, String>) = Unit
            },
            appVersion = "test",
        ),
    )

    private class Picks(private val uri: Uri) : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                dispatchResult(requestCode, uri)
            }
        }
    }

    @After
    fun forgetTheFile() {
        picked.delete()
    }

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides Picks(Uri.fromFile(picked))) {
            TotumTheme {
                if (onPage) ImportExportScreen(container, onBack = {}, tell = { told += it.words })
            }
        }
    }

    private fun press(button: Int) =
        compose.onNodeWithText(context.getString(button)).performScrollTo().performClick()

    private fun waitForWords(words: String) = compose.waitUntil(WAIT_MS) {
        compose.onAllNodesWithText(words).fetchSemanticsNodes().isNotEmpty()
    }

    private fun leaveWhileItRuns() {
        compose.waitUntil(WAIT_MS) { container.operations.running.value.isNotEmpty() }
        onPage = false
        compose.waitForIdle()
        assertTrue("leaving the page must not cut it off", container.operations.running.value.isNotEmpty())
        gate.complete(Unit)
        compose.waitUntil(WAIT_MS) { told.isNotEmpty() }
    }

    @Test
    fun aBackupGoesOnAfterThePageIsLeftAndTheFileIsWhole() {
        picked.writeText("x".repeat(LONGER_THAN_A_BACKUP))
        show()

        press(R.string.backup_create)
        leaveWhileItRuns()

        assertEquals(listOf(context.getString(R.string.backup_written)), told)
        assertTrue(
            "nothing of the file that was there may be left behind the new one",
            BackupCodec.decode(picked.readText()) is BackupReadResult.Ok,
        )
    }

    @Test
    fun aRestoreGoesOnAfterThePageIsLeft() {
        picked.writeText(BackupCodec.encode(Backup(createdAtEpochMs = 1)))
        show()

        press(R.string.backup_restore)
        leaveWhileItRuns()

        assertEquals(listOf(context.getString(R.string.backup_restored, 0, 0, 0, 0)), told)
    }

    @Test
    fun anExportGoesOnAfterThePageIsLeft() {
        show()

        press(R.string.import_export_export_button)
        leaveWhileItRuns()

        assertEquals(listOf(context.getString(R.string.import_export_export_done)), told)
        assertTrue(picked.readText().contains("<opml"))
    }

    @Test
    fun aRestoreThatFailsSaysWhyAndTheAppGoesOn() {
        picked.writeText(BackupCodec.encode(Backup(createdAtEpochMs = 1)))
        show()

        press(R.string.backup_restore)
        gate.completeExceptionally(IllegalStateException("the disk is full"))

        waitForWords(context.getString(R.string.drive_backup_restore_failed_why, "the disk is full"))
        assertEquals("on the page it is said there, not twice", emptyList<String>(), told)
    }

    @Test
    fun anImportFileThatCannotBeReadSaysSo() {
        picked.delete()
        show()

        press(R.string.import_export_import_button)

        waitForWords(context.getString(R.string.backup_failed))
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val LONGER_THAN_A_BACKUP = 20_000
    }
}
