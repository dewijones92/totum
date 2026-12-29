package com.dewijones92.totum.parts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.graphics.drawable.IconCompat
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.pins.HomeScreenDoor
import com.dewijones92.totum.pins.HomeScreenShortcuts
import com.dewijones92.totum.pins.PinIconTap
import com.dewijones92.totum.pins.PinIconTaps

/** Behind the icons Totum put on the home screen itself. Not exported, so nobody else can ask for the lock. */
class HomeIconActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pin = HomeScreenShortcuts.keyFrom(intent.data)
        val hasItsOwnScreen = if (pin == null) opensItsOwnScreen() else false
        if (pin != null) PinIconTaps.tapped(PinIconTap(pin, HomeScreenShortcuts.locksOnOpen(intent.data)))
        if (!hasItsOwnScreen) {
            startActivity(MainActivity.intent(this, openPlayer = false).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
        finish()
    }

    private fun opensItsOwnScreen(): Boolean {
        val key = PartDoors.keyIn(intent.data)
        val doors = PartDoors((application as TotumApplication).container)
        val opened = doors.open(this, key, PartWay.OWN_ICON, intent.getBooleanExtra(EXTRA_LOCK, false))
        return opened && TotumPart.of(key)?.opens is PartOpens.Screen
    }

    companion object {
        private const val EXTRA_LOCK = "part.lock"

        fun intent(context: Context, part: TotumPart, locked: Boolean = false): Intent =
            intent(context, PartDoors.link(part)).putExtra(EXTRA_LOCK, locked)

        fun intent(context: Context, opens: Uri): Intent =
            Intent(Intent.ACTION_VIEW, opens, context, HomeIconActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

internal fun Context.doorOf(part: TotumPart, locked: Boolean = false): HomeScreenDoor = HomeScreenDoor(
    key = "part-${part.key}" + if (locked) "#locked" else "",
    label = (if (locked) "👶 " else "") + resources.nameOf(part),
    icon = IconCompat.createWithResource(this, part.look.homeIcon),
    intent = HomeIconActivity.intent(this, part, locked),
)
