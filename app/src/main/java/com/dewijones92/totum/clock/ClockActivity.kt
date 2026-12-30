package com.dewijones92.totum.clock

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind
import com.dewijones92.totum.parts.PartOnScreen
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.reminders.kit.AlarmFocus
import com.dewijones92.totum.reminders.kit.AlarmVoice
import com.dewijones92.totum.reminders.kit.Utterance
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.theme.TotumTheme

class ClockActivity : ComponentActivity() {
    private var big by mutableStateOf<BigOf?>(null)
    private val container by lazy { (application as TotumApplication).container }
    private val clock get() = container.clock
    private val signs = lazy {
        AlarmVoice(this, ClockController.TAG, LoweredPlayback(container.playbackController, AlarmFocus(this, TAG)))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show(BigOf.fromKey(intent.getStringExtra(EXTRA_BIG)), "asked again")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_BIG, big?.key)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val key = if (savedInstanceState == null) {
            intent.getStringExtra(EXTRA_BIG)
        } else {
            savedInstanceState.getString(EXTRA_BIG)
        }
        show(BigOf.fromKey(key), if (savedInstanceState == null) "opened" else "put back")
        setContent {
            val memory by clock.view.collectAsStateWithLifecycle()
            val asked = big
            val shown = asked?.let(memory::shownFor)
            LaunchedEffect(asked, shown) { if (asked != shown) wentAway(asked, shown) }
            if (shown == null) {
                TotumTheme {
                    PartOnScreen(TotumPart.CLOCK) {
                        ClockScreen(
                            clock,
                            onBack = ::finish,
                            onBig = { show(it, "the clock's page") },
                            modifier = Modifier.safeDrawingPadding(),
                            teller = container.teller,
                        )
                    }
                }
            } else {
                BackHandler { show(null, "back") }
                InFront()
                BigView(shown, clock, BigDoors({ show(it, "the big view") }, ::soundASign), container.teller)
            }
        }
    }

    override fun onDestroy() {
        if (signs.isInitialized()) signs.value.shutdown()
        super.onDestroy()
    }

    @Composable
    private fun InFront() = LifecycleResumeEffect(clock) {
        clock.bigViewInFront = true
        onPauseOrDispose { clock.bigViewInFront = false }
    }

    private fun show(asked: BigOf?, why: String) {
        val now = clock.now()
        val memory = clock.view.value
        val ended = (asked as? BigOf.Timer)?.let { memory.timer(it.id)?.ended } == true
        big = if (clock.padlock.locked.value && !ended) memory.staysWhileLocked(big, now) else asked
        val overTheLockScreen = big is BigOf.Timer
        setShowWhenLocked(overTheLockScreen)
        setTurnScreenOn(overTheLockScreen)
        Diag.log(TAG, "dewidebug clock page $why: asked=${asked?.key} shows=${big?.key ?: "the page"}")
    }

    private fun wentAway(asked: BigOf?, shown: BigOf?) {
        if (asked is BigOf.Ready && shown == null) {
            container.teller.tell(Message.Plain(getString(R.string.clock_ready_gone), TAG))
        }
        show(shown, "what was shown is not there any more")
    }

    private fun soundASign() = signs.value.say(Utterance.Clip(R.raw.clock_sign, "a sign"), SIGN_VOLUME_PERCENT)

    companion object {
        private const val TAG = ClockController.TAG
        private const val EXTRA_BIG = "clock.big"
        private const val SIGN_VOLUME_PERCENT = 60

        fun intent(context: Context, big: BigOf? = null): Intent = Intent(context, ClockActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(EXTRA_BIG, big?.key)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun pending(context: Context, big: BigOf?): PendingIntent {
            val key = NoticeKey(NoticeKind.CLOCK_PAGE, big?.key.orEmpty())
            return PendingIntent.getActivity(
                context,
                key.kind.code,
                key.identify(intent(context, big)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
