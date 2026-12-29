package com.dewijones92.totum.support

import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.SourceSkips
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.AppPreferences.Settings

private class Setting(
    val field: String,
    val read: (Settings) -> Any?,
    val write: AppPreferences.(now: Settings, found: Settings) -> Unit,
)

private fun AppPreferences.putBackSources(now: Settings, found: Settings) {
    (found.inboxSources - now.inboxSources).forEach { setInboxSource(SourceId(it), true) }
    (now.inboxSources - found.inboxSources).forEach { setInboxSource(SourceId(it), false) }
}

private fun AppPreferences.putBackQuietGroups(now: Settings, found: Settings) {
    (found.quietGroups - now.quietGroups).forEach { setGroupNotifications(it, false) }
    (now.quietGroups - found.quietGroups).forEach { setGroupNotifications(it, true) }
}

private fun AppPreferences.putBackSwitchOffTargets(now: Settings, found: Settings) {
    (found.switchOffTargets - now.switchOffTargets).forEach { setSwitchOffWhenTimerEnds(it, true) }
    (now.switchOffTargets - found.switchOffTargets).forEach { setSwitchOffWhenTimerEnds(it, false) }
}

private fun AppPreferences.putBackSourceSkips(now: Settings, found: Settings) {
    (now.sourceSkips.keys + found.sourceSkips.keys)
        .filter { now.sourceSkips[it] != found.sourceSkips[it] }
        .forEach { setSourceSkips(it, found.sourceSkips[it] ?: SourceSkips()) }
}

private val SETTINGS = listOf(
    Setting("wifiMaxHeight", { it.wifiMaxHeight }) { _, found -> setWifiMaxHeight(found.wifiMaxHeight) },
    Setting(
        "cellularMaxHeight",
        { it.cellularMaxHeight }
    ) { _, found -> setCellularMaxHeight(found.cellularMaxHeight) },
    Setting("autoPlayNext", { it.autoPlayNext }) { _, found -> setAutoPlayNext(found.autoPlayNext) },
    Setting("sabrPlayback", { it.sabrPlayback }) { _, found -> setSabrPlayback(found.sabrPlayback) },
    Setting("homeServer", { it.homeServerBase to it.prowlarrApiKey }) { _, found ->
        setHomeServer(found.homeServerBase, found.prowlarrApiKey)
        setHomeServerToken(found.homeServerToken)
    },
    Setting("homeServerToken", { it.homeServerToken }) { _, found -> setHomeServerToken(found.homeServerToken) },
    Setting(
        "autoDownloadQueue",
        { it.autoDownloadQueue }
    ) { _, found -> setAutoDownloadQueue(found.autoDownloadQueue) },
    Setting("autoDownloadWifiOnly", { it.autoDownloadWifiOnly }) { _, found ->
        setAutoDownloadWifiOnly(found.autoDownloadWifiOnly)
    },
    Setting("playbackMode", { it.playbackMode }) { _, found -> setPlaybackMode(found.playbackMode) },
    Setting("downloadChoice", { it.downloadChoice }) { _, found -> setDownloadChoice(found.downloadChoice) },
    Setting("downloadPlace", { it.downloadPlace }) { _, found -> setDownloadPlace(found.downloadPlace) },
    Setting("playPlacement", { it.playPlacement }) { _, found -> setPlayPlacement(found.playPlacement) },
    Setting("radioVariety", { it.radioVariety }) { _, found -> setRadioVariety(found.radioVariety) },
    Setting("shuffleIncludeShorts", { it.shuffleIncludeShorts }) { _, found ->
        setShuffleIncludeShorts(found.shuffleIncludeShorts)
    },
    Setting("shuffleRandomStarts", { it.shuffleRandomStarts }) { _, found ->
        setShuffleRandomStarts(found.shuffleRandomStarts)
    },
    Setting("copyHomeOnWifi", { it.copyHomeOnWifi }) { _, found -> setCopyHomeOnWifi(found.copyHomeOnWifi) },
    Setting("askWhoTalks", { it.askWhoTalks }) { _, found -> setAskWhoTalks(found.askWhoTalks) },
    Setting("labelsWhileCharging", { it.labelsWhileCharging }) { _, found ->
        setLabelsWhileCharging(found.labelsWhileCharging)
    },
    Setting("sharePlaylists", { it.sharePlaylists }) { _, found -> setSharePlaylists(found.sharePlaylists) },
    Setting("mediaFilter", { it.mediaFilter }) { _, found -> setMediaFilter(found.mediaFilter) },
    Setting("skipCategories", { it.skipCategories }) { _, found -> setSkipCategories(found.skipCategories) },
    Setting("silenceMode", { it.silenceMode }) { _, found -> setSilenceMode(found.silenceMode) },
    Setting("feedHiddenUntilAsked", { it.feedHiddenUntilAsked }) { _, found ->
        setFeedHiddenUntilAsked(found.feedHiddenUntilAsked)
    },
    Setting("gaplessQueue", { it.gaplessQueue }) { _, found -> setGaplessQueue(found.gaplessQueue) },
    Setting("exploreByDefault", { it.exploreByDefault }) { _, found -> setExploreByDefault(found.exploreByDefault) },
    Setting("exploreCap", { it.exploreCap }) { _, found -> setExploreCap(found.exploreCap) },
    Setting("rewindOnResume", { it.rewindOnResume }) { _, found -> setRewindOnResume(found.rewindOnResume) },
    Setting("silentTailEnds", { it.silentTailEnds }) { _, found -> setSilentTailEnds(found.silentTailEnds) },
    Setting("captions", { it.captions }) { _, found -> setCaptions(found.captions) },
    Setting("secondCaptionLanguage", { it.secondCaptionLanguage }) { _, found ->
        setSecondCaptionLanguage(found.secondCaptionLanguage)
    },
    Setting("inboxAll", { it.inboxAll }) { _, found -> setInboxAll(found.inboxAll) },
    Setting("inboxSources", { it.inboxSources }, AppPreferences::putBackSources),
    Setting("quietGroups", { it.quietGroups }, AppPreferences::putBackQuietGroups),
    Setting("switchOffTargets", { it.switchOffTargets }, AppPreferences::putBackSwitchOffTargets),
    Setting("youTubeUploadAlerts", { it.youTubeUploadAlerts }) { _, found ->
        setYouTubeUploadAlerts(found.youTubeUploadAlerts)
    },
    Setting("podcastEpisodeAlerts", { it.podcastEpisodeAlerts }) { _, found ->
        setPodcastEpisodeAlerts(found.podcastEpisodeAlerts)
    },
    Setting("sourceSkips", { it.sourceSkips }, AppPreferences::putBackSourceSkips),
    Setting("repeatMode", { it.repeatMode }) { _, found -> setRepeatMode(found.repeatMode) },
    Setting("tidyQueue", { it.tidyQueue }) { _, found -> setTidyQueue(found.tidyQueue) },
    Setting("tidyAfterDays", { it.tidyAfterDays }) { _, found -> setTidyAfterDays(found.tidyAfterDays) },
    Setting("dataLimitMb", { it.dataLimitMb }) { _, found -> setDataLimitMb(found.dataLimitMb) },
    Setting(
        "sendReportsToHome",
        { it.sendReportsToHome }
    ) { _, found -> setSendReportsToHome(found.sendReportsToHome) },
    Setting("reportGesture", { it.reportGesture }) { _, found -> setReportGesture(found.reportGesture) },
)

internal fun AppPreferences.putBack(found: Settings): List<String> {
    val now = settings.value
    val differing = SETTINGS.filter { it.read(now) != it.read(found) }
    differing.forEach { it.write(this, now, found) }
    return differing.map { it.field }
}
