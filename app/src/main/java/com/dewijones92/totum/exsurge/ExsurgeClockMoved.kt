package com.dewijones92.totum.exsurge

import java.time.Instant

fun ExsurgeController.clockMoved(source: String) {
    refresh()
    val here = view.value
    updateSettings(source) { it.remindingFrom(here) }
    dispatch(ExsurgeEvent.SettingsChanged, source)
    dispatch(ExsurgeEvent.Tick, source)
}

private fun ExsurgeSettings.remindingFrom(here: ExsurgeView): ExsurgeSettings {
    val planned = remindAtEpochMs?.let(Instant::ofEpochMilli) ?: return this
    if (enabled || !planned.isAfter(here.at)) return this
    return copy(remindAtEpochMs = nextActiveStart(here.at, here.zone)?.toEpochMilli())
}
