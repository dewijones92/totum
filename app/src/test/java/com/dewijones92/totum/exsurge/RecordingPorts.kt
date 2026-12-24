package com.dewijones92.totum.exsurge

import java.time.Instant

internal class RecordingPorts : ExsurgePorts {
    var reminders = 0
    val wakes = mutableListOf<Instant?>()
    val takeovers = mutableListOf<TakeoverRequest>()
    val cues = mutableListOf<Cue>()
    val haptics = mutableListOf<Haptic>()
    var hides = 0
    var opened = 0
    var pauses = 0
    var resumes = 0
    var continued = 0
    var views = 0

    override fun scheduleWake(at: Instant?) {
        wakes += at
    }
    override fun showTakeover(request: TakeoverRequest) {
        takeovers += request
    }
    override fun hideTakeover() {
        hides++
    }
    override fun speak(cue: Cue, summonsId: Long, volumePercent: Int) {
        cues += cue
    }
    override fun buzz(haptic: Haptic) {
        haptics += haptic
    }
    override fun openDestination(settings: ExsurgeSettings): Boolean {
        opened++
        return true
    }
    override fun pausePlayback(): Boolean {
        pauses++
        return true
    }
    override fun resumePlayback(): String {
        resumes++
        return "resumed"
    }
    override fun continueTotum(): String {
        continued++
        return "continued"
    }
    override fun remindItIsOff() {
        reminders++
    }

    override fun viewChanged(view: ExsurgeView) {
        views++
    }
}
