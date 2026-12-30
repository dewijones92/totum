package com.dewijones92.totum.ui.queue

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.targets.wake.WakeGate
import com.dewijones92.totum.targets.wake.Wakes
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import java.util.concurrent.CopyOnWriteArrayList

/** The whole app on the Videos tab of a phone that is not at home, with one TV that sleeps. */
internal class SleepyTvShell(private val compose: ComposeContentTestRule) {

    private class Pi : TargetsApi {
        @Volatile var tv = TargetState(
            Target(ID, "The living room TV", TargetKind.TV),
            entries = listOf(
                TargetEntry(
                    BackupItem("a", "feed", "How bridges stand", contentKind = "STANDARD", playbackType = "AUDIO"),
                ),
            ),
            at = 0,
            power = TargetPower.ASLEEP,
            canSwitchOff = true,
        )
        val sent = CopyOnWriteArrayList<TargetAction>()

        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            sent += control.action
            if (control.action == TargetAction.WAKE) tv = tv.copy(power = TargetPower.WAKING)
            if (control.action == TargetAction.SWITCH_OFF) tv = tv.copy(power = TargetPower.ASLEEP, playing = false)
            return HomeAnswer.Ok(tv)
        }
    }

    private val pi = Pi()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = FakeAppContainer(targetsApi = pi, targetWakes = Wakes(WakeGate({ false })))

    val sent: List<TargetAction> get() = pi.sent
    val chosen: String? get() = container.targets.selected.value

    fun open(tv: (TargetState) -> TargetState = { it }) {
        pi.tv = tv(pi.tv)
        compose.setContent { TotumTheme { AppShell(container) } }
        compose.waitUntil(WAIT_MS) { container.targets.options.value.size > 1 }
        compose.onNode(hasText(context.getString(R.string.destination_videos)) and hasClickAction()).performClick()
        comesUp(PLAY_ON_ROW_TAG)
    }

    fun openTheList(chosenNow: String = "📱 This phone ▾") {
        compose.onNodeWithText(chosenNow).performClick()
        comesUp(PLAY_ON_OPTION_PREFIX + ID)
    }

    fun pickTheTv() {
        openTheList()
        compose.onNodeWithTag(PLAY_ON_OPTION_PREFIX + ID).performClick()
        comesUp(WAKE_QUESTION_TAG)
    }

    fun backToThePhone() = compose.runOnUiThread { container.targets.choosePhone() }

    fun comesOn() {
        pi.tv = pi.tv.copy(power = TargetPower.ON)
    }

    fun comesUp(tag: String) =
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    fun goesAway(tag: String) =
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }

    fun isSent(vararg actions: TargetAction) = compose.waitUntil(WAIT_MS) { sent == actions.toList() }

    companion object {
        const val ID = "tv"
        private const val WAIT_MS = 15_000L
    }
}
