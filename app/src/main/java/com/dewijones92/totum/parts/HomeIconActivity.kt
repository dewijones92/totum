package com.dewijones92.totum.parts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.graphics.drawable.IconCompat
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.pins.HomeScreenDoor

/** Behind the icons Totum put on the home screen itself. Not exported, so nobody else can ask for the lock. */
class HomeIconActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val key = PartDoors.keyIn(intent.data)
        val container = (application as TotumApplication).container
        val opened = PartDoors(container).open(this, key, PartWay.OWN_ICON, intent.getBooleanExtra(EXTRA_LOCK, false))
        val hasItsOwnScreen = opened && TotumPart.of(key)?.let(container::leavesTotumsPage) == true
        if (!hasItsOwnScreen) startActivity(MainActivity.intent(this, openPlayer = false))
        finish()
    }

    companion object {
        private const val EXTRA_LOCK = "part.lock"

        fun intent(context: Context, part: TotumPart, locked: Boolean = false): Intent =
            Intent(Intent.ACTION_VIEW, PartDoors.link(part), context, HomeIconActivity::class.java)
                .putExtra(EXTRA_LOCK, locked)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

internal fun Context.doorOf(part: TotumPart, locked: Boolean = false): HomeScreenDoor = HomeScreenDoor(
    key = "part-${part.key}" + if (locked) "#locked" else "",
    label = (if (locked) "👶 " else "") + resources.nameOf(part),
    icon = IconCompat.createWithResource(this, part.look.homeIcon),
    intent = HomeIconActivity.intent(this, part, locked),
)
