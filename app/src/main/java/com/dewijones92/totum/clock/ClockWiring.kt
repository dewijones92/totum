package com.dewijones92.totum.clock

import android.content.Context
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.withExtra
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.common.Padlock
import com.dewijones92.totum.ui.player.GestureLockFlag
import com.dewijones92.totum.ui.player.sharedPrefsGestureLockStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

fun clockController(context: Context, scope: CoroutineScope, others: (TimerNews) -> Unit): ClockController {
    val flags = sharedPrefsGestureLockStore(context)
    val padlock = Padlock(ClockController.LOCK_TAG, flags.load(GestureLockFlag.CLOCK_LOCKED)) {
        flags.save(GestureLockFlag.CLOCK_LOCKED, it)
    }
    Diag.log(ClockController.TAG, "dewidebug clock controller created")
    return ClockController(SharedPrefsClockStore(context), AndroidClockPorts(context, others), padlock)
        .also { it.followsItsPadlock(scope) }
}

internal fun ClockController.followsItsPadlock(scope: CoroutineScope) {
    scope.launch {
        padlock.locked.drop(1).collect { locked ->
            if (!locked) quietAll("the padlock was opened")
            showAgain(if (locked) "locked" else "unlocked")
        }
    }
}

internal fun BackupService.BackupSettings.withClock(clock: ClockController): BackupService.BackupSettings =
    withExtra(
        key = BACKUP_KEY,
        tag = ClockController.TAG,
        what = "ready-made timers and the clock's choices",
        read = { ClockCodec.encodeKept(clock.view.value) },
        apply = { text -> clock.tell(ClockEvent.Restore(ClockCodec.decodeKept(text)), "backup restore") },
    )

private const val BACKUP_KEY = "clock.v1"
