package com.dewijones92.totum.clock

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.reminders.kit.collapseAndOpen

class ClockTileService : TileService() {
    private val clock get() = (application as TotumApplication).container.clock

    override fun onStartListening() {
        val tile = qsTile ?: return
        val now = clock.now()
        val soonest = clock.view.value.soonest(now)
        tile.label = getString(R.string.clock_name)
        tile.subtitle = soonest?.let { getString(R.string.clock_ends_at, atTime(now.wallMs + it.leftMs(now))) }
        tile.state = if (soonest != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        val soonest = clock.view.value.soonest(clock.now())
        collapseAndOpen(ClockActivity.intent(this, soonest?.let { BigOf.Timer(it.id) }), 0)
    }
}
