package com.dewijones92.totum.exsurge

import android.app.Activity
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.reminders.kit.FirstTouches
import com.dewijones92.totum.reminders.kit.KeepScreenAwake
import com.dewijones92.totum.reminders.kit.OverAPin
import com.dewijones92.totum.reminders.kit.showOverLockScreen
import com.dewijones92.totum.theme.LocalLaurel
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.growingPill
import com.dewijones92.totum.ui.settings.SnappingSlider
import java.lang.ref.WeakReference
import java.time.Duration

class TakeoverActivity : ComponentActivity() {
    private val exsurge get() = (application as TotumApplication).container.exsurge
    private val firstTouches = FirstTouches()
    private var inside = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        live += WeakReference(this)
        inside = OverAPin.openedInside(this)
        val goNow = intent.getBooleanExtra(EXTRA_GO, false)
        val state = exsurge.view.value.memory.state.label()
        Diag.log(ExsurgeController.TAG, "dewidebug exsurge takeover shown state=$state go=$goNow")
        if (goNow) go()
        setContent {
            BackHandler(enabled = inside) {
                Diag.log(ExsurgeController.TAG, "dewidebug exsurge back pressed over the pinned app; ignored")
            }
            TotumTheme(darkTheme = false) {
                KeepScreenAwake("exsurge takeover")
                val view by exsurge.view.collectAsStateWithLifecycle()
                LaunchedEffect(view.memory.state) {
                    val state = view.memory.state
                    val summoning = state is ExsurgeState.Summoned || state is ExsurgeState.Snoozed
                    if (!summoning) finish()
                }
                val destination =
                    remember(view.settings.destinationPackage) { destinationLabel(view.settings.destinationPackage) }
                TakeoverScreen(
                    view = view,
                    destination = destination,
                    onGo = ::go,
                    onJustWalk = { justWalk() },
                    onContinueTotum = { startBreak(ExsurgeEvent.ContinueTotum) },
                    onSnooze = { exsurge.dispatch(ExsurgeEvent.Snooze, "takeover") },
                    onBreakMinutes = { minutes -> chooseBreak(exsurge, minutes) },
                    onSnoozeMinutes = { minutes -> chooseSnooze(exsurge, minutes) },
                    onSkip = { exsurge.dispatch(ExsurgeEvent.Skip, "takeover") },
                    onRestartClock = { minutes ->
                        restartClock(this, exsurge, minutes, view.settings.sittingMinutes, "takeover")
                        finish()
                    },
                )
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        inside && firstTouches.drops(event.actionMasked) || super.dispatchTouchEvent(event)

    override fun onResume() {
        super.onResume()
        firstTouches.shown()
        resumed = true
        ExsurgeNotifications(this).cancelSummons()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_GO, false)) go()
    }

    override fun onDestroy() {
        live.removeAll { it.get().let { held -> held == null || held === this } }
        super.onDestroy()
    }

    private fun destinationLabel(packageName: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(if (packageName == LOQUAX_PACKAGE) "Loquax" else packageName)

    private fun go() = startBreak(ExsurgeEvent.Go)

    private fun startBreak(event: ExsurgeEvent) = afterUnlock(event.toString()) { how ->
        exsurge.dispatch(event, "takeover ($how)")
        finish()
    }

    private fun afterUnlock(action: String, proceed: (String) -> Unit) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return proceed("unlocked")
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = proceed("keyguard dismissed")
                override fun onDismissCancelled() {
                    Diag.log(ExsurgeController.TAG, "dewidebug exsurge $action waiting: unlock cancelled")
                }
                override fun onDismissError() {
                    Diag.warn(ExsurgeController.TAG, "dewidebug exsurge $action: keyguard dismiss failed; going anyway")
                    proceed("keyguard error")
                }
            },
        )
    }

    private fun justWalk() {
        exsurge.dispatch(ExsurgeEvent.JustWalk, "takeover")
        finish()
    }

    companion object {
        private const val EXTRA_GO = "exsurge.go"
        private val live = mutableListOf<WeakReference<Activity>>()

        @Volatile
        var resumed: Boolean = false
            private set

        fun intent(context: Context, go: Boolean = false): Intent = Intent(context, TakeoverActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION
            )
            .putExtra(EXTRA_GO, go)

        fun pending(context: Context, go: Boolean = false): PendingIntent = PendingIntent.getActivity(
            context,
            if (go) REQUEST_GO else REQUEST_SHOW,
            intent(context, go),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun finishAll() {
            live.toList().forEach { it.get()?.finish() }
        }

        private const val REQUEST_SHOW = 7330
        private const val REQUEST_GO = 7331
    }
}

@Composable
fun TakeoverScreen(
    view: ExsurgeView,
    destination: String,
    onGo: () -> Unit,
    onJustWalk: () -> Unit,
    onContinueTotum: () -> Unit,
    onSnooze: () -> Unit,
    onSkip: () -> Unit,
    onBreakMinutes: (Int) -> Unit = {},
    onSnoozeMinutes: (Int) -> Unit = {},
    onRestartClock: (Int) -> Unit = {},
) {
    var restarting by remember { mutableStateOf(false) }
    if (restarting) {
        RestartClockDialog(
            usualMinutes = view.settings.sittingMinutes,
            onRestart = { minutes ->
                restarting = false
                onRestartClock(minutes)
            },
            onDismiss = {
                Diag.log(
                    ExsurgeController.TAG,
                    "dewidebug exsurge takeover restart-clock picker closed, clock untouched"
                )
                restarting = false
            },
        )
    }
    val summoned = view.memory.state as? ExsurgeState.Summoned
    val sat = (view.memory.state as? ExsurgeState.Summoned)?.let {
        val limit = it.summons.satMinutes ?: view.settings.sittingMinutes
        Duration.between(it.summons.firstCalledAt, view.at).toMinutes() + limit
    }
        ?: view.settings.sittingMinutes.toLong()
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val faceSize = minOf(FACE_SIZE, maxHeight * FACE_SHARE_OF_HEIGHT)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            ) {
                TakeoverHeading(faceSize, view.stats)
                summoned?.let {
                    Text(
                        stringResource(R.string.exsurge_takeover_call, it.call),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.exsurge_takeover_subtitle, sat.toInt(), view.settings.breakMinutes),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                BreakSlider(view.settings.breakMinutes, onBreakMinutes)
                Spacer(Modifier.height(20.dp))
                TakeoverButtons(
                    destination,
                    view.settings.snoozeMinutes,
                    onGo,
                    onJustWalk,
                    onContinueTotum,
                    onSnooze,
                    onSkip,
                    onSnoozeMinutes,
                    onRestartClock = {
                        Diag.log(
                            ExsurgeController.TAG,
                            "dewidebug exsurge takeover restart-clock picker opened, " +
                                "usual ${view.settings.sittingMinutes}m"
                        )
                        restarting = true
                    },
                )
            }
        }
    }
}

@Composable
private fun TakeoverButtons(
    destination: String,
    snoozeMinutes: Int,
    onGo: () -> Unit,
    onJustWalk: () -> Unit,
    onContinueTotum: () -> Unit,
    onSnooze: () -> Unit,
    onSkip: () -> Unit,
    onSnoozeMinutes: (Int) -> Unit,
    onRestartClock: () -> Unit,
) {
    Button(
        onClick = onGo,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        shape = growingPill(GO_HEIGHT),
        modifier = Modifier.fillMaxWidth().heightIn(min = GO_HEIGHT).testTag("exsurge-go"),
    ) {
        Text(
            stringResource(R.string.exsurge_action_go_to, destination),
            fontSize = 32.sp,
            lineHeight = 38.sp,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.ExtraBold
        )
    }
    Spacer(Modifier.height(12.dp))
    OutlinedButton(
        onClick = onJustWalk,
        shape = growingPill(OTHER_HEIGHT),
        modifier = Modifier.fillMaxWidth().heightIn(min = OTHER_HEIGHT).testTag("exsurge-walk"),
    ) {
        Text(
            stringResource(R.string.exsurge_action_just_walk),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
    Spacer(Modifier.height(12.dp))
    OutlinedButton(
        onClick = onContinueTotum,
        shape = growingPill(OTHER_HEIGHT),
        modifier = Modifier.fillMaxWidth().heightIn(min = OTHER_HEIGHT).testTag("exsurge-continue")
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.exsurge_action_continue_totum),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                stringResource(R.string.exsurge_action_continue_totum_detail),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
    }
    Spacer(Modifier.height(16.dp))
    MinutesSlider(
        stringResource(R.string.exsurge_takeover_snooze_length),
        snoozeGrid(snoozeMinutes),
        snoozeMinutes,
        "exsurge-snooze-length",
        onSnoozeMinutes,
    )
    TextButton(onClick = onSnooze, modifier = Modifier.testTag("exsurge-snooze")) {
        Text(stringResource(R.string.exsurge_action_snooze, snoozeMinutes))
    }
    TextButton(onClick = onRestartClock, modifier = Modifier.testTag("exsurge-restart")) {
        Text(stringResource(R.string.exsurge_action_restart_clock))
    }
    TextButton(onClick = onSkip, modifier = Modifier.testTag("exsurge-skip")) {
        Text(stringResource(R.string.exsurge_action_skip))
    }
}

@Composable
private fun BreakSlider(minutes: Int, onChoose: (Int) -> Unit) = MinutesSlider(
    stringResource(R.string.exsurge_takeover_break_length),
    breakGrid(),
    minutes,
    "exsurge-break",
    onChoose,
)

@Composable
private fun MinutesSlider(label: String, grid: SliderGrid, value: Int, tag: String, onChoose: (Int) -> Unit) {
    val resources = LocalResources.current
    SnappingSlider(
        label = label,
        value = value,
        range = grid.range,
        step = grid.step,
        shown = { resources.getQuantityString(R.plurals.exsurge_unit_minutes, it, it) },
        tag = tag,
        onCommit = onChoose,
    )
}

private fun chooseSnooze(exsurge: ExsurgeController, minutes: Int) {
    Diag.log(ExsurgeController.TAG, "dewidebug exsurge takeover snooze length chosen=${minutes}m")
    exsurge.updateSettings("takeover slider: snooze length") { it.copy(snoozeMinutes = minutes) }
}

private fun chooseBreak(exsurge: ExsurgeController, minutes: Int) {
    Diag.log(ExsurgeController.TAG, "dewidebug exsurge takeover break length chosen=${minutes}m")
    exsurge.updateSettings("takeover slider: break length") { it.copy(breakMinutes = minutes) }
}

internal data class SliderGrid(val range: IntRange, val step: Int)

internal fun breakGrid(): SliderGrid = SliderGrid(ExsurgeSettings.BREAK_RANGE, BREAK_STEP)

internal fun snoozeGrid(chosen: Int): SliderGrid {
    val coarse = SliderGrid(SNOOZE_COARSE_RANGE, SNOOZE_COARSE_STEP)
    val onTheGrid = chosen in coarse.range && (chosen - coarse.range.first) % coarse.step == 0
    return if (onTheGrid) coarse else SliderGrid(ExsurgeSettings.SNOOZE_RANGE, BREAK_STEP)
}

private const val BREAK_STEP = 1
private const val SNOOZE_COARSE_STEP = 5
private val SNOOZE_COARSE_RANGE = 5..60
private val FACE_SIZE = 220.dp
private const val FACE_SHARE_OF_HEIGHT = 0.3f
private val GO_HEIGHT = 96.dp
private val OTHER_HEIGHT = 64.dp

@Composable
private fun TakeoverHeading(faceSize: Dp, stats: ExsurgeStats) {
    val laurel = LocalLaurel.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(faceSize + MEDALLION_RIM)
            .background(laurel.container, CircleShape)
            .border(MEDALLION_STROKE, laurel.accent, CircleShape),
    ) {
        SurgiusFace(Mood.SUMMONING, stringResource(R.string.exsurge_surgius), Modifier.size(faceSize))
    }
    Spacer(Modifier.height(16.dp))
    Text(
        stringResource(R.string.exsurge_takeover_title),
        style = MaterialTheme.typography.displayLarge,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
    )
    Text(
        pluralStringResource(R.plurals.exsurge_rank_badge, stats.laurels, stats.rank.latin, stats.laurels),
        style = MaterialTheme.typography.labelLarge,
        color = laurel.accent,
    )
}

private val MEDALLION_RIM = 24.dp
private val MEDALLION_STROKE = 4.dp
