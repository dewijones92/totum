package com.dewijones92.totum.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.domain.OfflineReadiness
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.Fold
import com.dewijones92.totum.ui.common.Folds
import com.dewijones92.totum.ui.common.LocalFolds
import com.dewijones92.totum.ui.common.foldTag
import com.dewijones92.totum.ui.queue.OfflinePlayable
import com.dewijones92.totum.ui.queue.OfflineSummary
import com.dewijones92.totum.ui.queue.QUEUE_PLAYABLE_CHIP_TAG
import org.junit.Rule
import org.junit.Test

/**
 * The queue says, in words, whether it can be listened to with no signal.
 *
 * Dewi, 2026-08-02: *"I expect the gui / labels etc to be very very clear"*. Rendered rather
 * than unit-tested because the thing being checked IS the wording on screen — `OfflineReadiness`
 * already has the arithmetic covered on the JVM, and a test asserting the numbers again would
 * prove nothing about what a person actually reads.
 *
 * Runs on CI's emulator with the rest of `connectedDebugAndroidTest`.
 */
class OfflineSummaryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val folds = Folds()

    private fun show(
        readiness: OfflineReadiness,
        autoDownloadOff: Boolean = false,
        waitingForWifi: Boolean = false,
        pausedForRoom: Boolean = false,
        playable: OfflinePlayable? = null,
    ) = composeTestRule.setContent {
        TotumTheme {
            CompositionLocalProvider(LocalFolds provides folds) {
                OfflineSummary(
                    readiness = readiness,
                    autoDownloadOff = autoDownloadOff,
                    waitingForWifi = waitingForWifi,
                    pausedForRoom = pausedForRoom,
                    playable = playable,
                )
            }
        }
    }

    private fun openIt() = composeTestRule.onNodeWithTag(foldTag(Fold.QUEUE_DOWNLOADS)).performClick()

    @Test
    fun foldedItIsOneShortLineAndTheFilterIsOneTapAway() {
        val ready = OfflineReadiness(ready = 73, downloading = 0, waiting = 0, unavailableOffline = 4)
        show(ready, playable = OfflinePlayable(73, false, false) {})

        composeTestRule.onNodeWithText("📱 73 on this phone").assertIsDisplayed()
        composeTestRule.onNodeWithTag(QUEUE_PLAYABLE_CHIP_TAG).assertDoesNotExist()

        openIt()
        composeTestRule.onNodeWithTag(QUEUE_PLAYABLE_CHIP_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("📱 73 on this phone · ☁️ 4 online only").assertIsDisplayed()
    }

    @Test
    fun aFilterThatHidesRowsStaysInSightWhileFolded() {
        val ready = OfflineReadiness(ready = 73, downloading = 0, waiting = 0, unavailableOffline = 4)
        show(ready, playable = OfflinePlayable(73, false, true) {})

        composeTestRule.onNodeWithTag(QUEUE_PLAYABLE_CHIP_TAG).assertIsDisplayed()
    }

    @Test
    fun aFullyDownloadedQueueSaysSoPlainly() {
        show(OfflineReadiness(ready = 12, downloading = 0, waiting = 0, unavailableOffline = 0))

        composeTestRule.onNodeWithText("📱 All 12 on this phone, ready to play offline").assertIsDisplayed()
    }

    /**
     * Dewi's actual queue: most items downloaded, a few members-only ones that never can be.
     * Saying "73 ready" alone would leave him wondering where the other 4 went.
     */
    @Test
    fun itemsThatCanNeverDownloadAreCountedSeparately() {
        show(OfflineReadiness(ready = 73, downloading = 0, waiting = 0, unavailableOffline = 4))

        openIt()
        composeTestRule.onNodeWithText("📱 73 on this phone · ☁️ 4 online only").assertIsDisplayed()
    }

    @Test
    fun whatCanNeverBeHereIsOneCountWhateverTheReason() {
        show(OfflineReadiness(ready = 10, downloading = 0, waiting = 0, unavailableOffline = 2, streamOnly = 1))

        openIt()
        composeTestRule.onNodeWithText("📱 10 on this phone · ☁️ 3 online only").assertIsDisplayed()
    }

    @Test
    fun workInProgressSaysHowMuchIsLeft() {
        show(OfflineReadiness(ready = 60, downloading = 1, waiting = 16, unavailableOffline = 0))

        composeTestRule.onNodeWithText("⬇️ 60 of 77 on this phone · 17 still to fetch").assertIsDisplayed()
    }

    @Test
    fun whatCanOnlyBeStreamedIsNamedApartSoTheNumbersAddUp() {
        show(OfflineReadiness(ready = 60, downloading = 1, waiting = 16, unavailableOffline = 0, streamOnly = 2))

        openIt()
        composeTestRule
            .onNodeWithText("⬇️ 60 of 77 on this phone · 17 still to fetch · ☁️ 2 online only")
            .assertIsDisplayed()
        TestShots.take("queue-offline-line-with-stream-only")
    }

    @Test
    fun aQueueThatIsReadyButForWhatCanOnlyBeStreamedDoesNotSayAll() {
        show(OfflineReadiness(ready = 12, downloading = 0, waiting = 0, unavailableOffline = 0, streamOnly = 1))

        openIt()
        composeTestRule.onNodeWithText("📱 12 on this phone · ☁️ 1 online only").assertIsDisplayed()
    }

    @Test
    fun aQueueOfNothingButStreamsSaysOnlyThat() {
        show(OfflineReadiness(ready = 0, downloading = 0, waiting = 0, unavailableOffline = 0, streamOnly = 3))

        composeTestRule.onNodeWithText("☁️ 3 online only").assertIsDisplayed()
    }

    @Test
    fun downloadsPausedForSignalAreNamedNotCountedAsFetching() {
        show(OfflineReadiness(ready = 60, downloading = 0, waiting = 0, unavailableOffline = 0, pausedForSignal = 3))

        composeTestRule.onNodeWithText("⏸️ Waiting for signal").assertIsDisplayed()
        openIt()
        composeTestRule.onNodeWithText("⏸️ Waiting for signal · 60 of 63 on this phone · 3 downloads paused")
            .assertIsDisplayed()
    }

    /**
     * The state that was completely invisible before, and the reason the default changed.
     * Waiting for Wi-Fi used to look identical to nothing happening at all.
     */
    @Test
    fun waitingForWifiIsNamedRatherThanLookingIdle() {
        show(
            OfflineReadiness(ready = 2, downloading = 0, waiting = 9, unavailableOffline = 0),
            waitingForWifi = true,
        )

        composeTestRule.onNodeWithText("📶 Waiting for Wi-Fi to download 9 items").assertIsDisplayed()
    }

    @Test
    fun pausedForSpaceIsNamedRatherThanLookingLikeProgress() {
        show(
            OfflineReadiness(ready = 2, downloading = 0, waiting = 9, unavailableOffline = 0),
            pausedForRoom = true,
        )

        composeTestRule.onNodeWithText("⚠️ Paused for space: 9 items not downloaded yet").assertIsDisplayed()
    }

    /** Singular reads as a sentence, not as "1 item(s)" — the point of the plurals. */
    @Test
    fun oneOutstandingItemReadsProperly() {
        show(
            OfflineReadiness(ready = 3, downloading = 0, waiting = 1, unavailableOffline = 0),
            waitingForWifi = true,
        )

        composeTestRule.onNodeWithText("📶 Waiting for Wi-Fi to download 1 item").assertIsDisplayed()
    }

    /**
     * A queue mid-fetch must read as progress, not as a problem. This is the state Dewi was
     * looking at when he said it was not clear what was downloading.
     */
    @Test
    fun oneItemDownloadingReadsAsProgress() {
        show(OfflineReadiness(ready = 40, downloading = 1, waiting = 36, unavailableOffline = 4))

        composeTestRule.onNodeWithText("⬇️ 40 of 81 on this phone · 37 still to fetch").assertIsDisplayed()
    }

    /** Automatic downloads switched off must never be reported as "still to fetch". */
    @Test
    fun automaticDownloadsBeingOffIsSaidOutLoud() {
        show(
            OfflineReadiness(ready = 0, downloading = 0, waiting = 5, unavailableOffline = 0),
            autoDownloadOff = true,
        )

        composeTestRule
            .onNodeWithText("⚪ Automatic downloads are off · 5 items not saved")
            .assertIsDisplayed()
    }
}
