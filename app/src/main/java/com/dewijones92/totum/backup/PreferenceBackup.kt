package com.dewijones92.totum.backup

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.domain.MediaFilter
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.decodeSourceSkips
import com.dewijones92.totum.domain.encodeSourceSkips
import com.dewijones92.totum.playback.CaptionChoice
import com.dewijones92.totum.playback.SilenceMode
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.DownloadPlace
import com.dewijones92.totum.settings.PlaybackMode

/**
 * Settings as flat strings for a backup, and back again.
 *
 * Written out by hand rather than reflected over [AppPreferences.Settings], so adding a
 * setting is a deliberate decision about whether it belongs in a backup — a device-shaped
 * preference (say a per-network quality cap) may well not belong on a different phone.
 * An unreadable or unknown value is skipped, leaving that setting at its current value.
 */
internal fun AppPreferences.asBackupSettings(): BackupService.BackupSettings =
    object : BackupService.BackupSettings {

        override fun export(): Map<String, String> = with(settings.value) {
            mapOf(
                KEY_AUTOPLAY to autoPlayNext.toString(),
                KEY_AUTO_DOWNLOAD to autoDownloadQueue.toString(),
                KEY_AUTO_DOWNLOAD_WIFI to autoDownloadWifiOnly.toString(),
                KEY_PLAYBACK_MODE to playbackMode.name,
                KEY_SKIP to skipCategories.joinToString(",") { it.id },
                KEY_WIFI_MAX to wifiMaxHeight.toString(),
                KEY_CELLULAR_MAX to cellularMaxHeight.toString(),
                KEY_FEED_HIDDEN to feedHiddenUntilAsked.toString(),
                KEY_GAPLESS to gaplessQueue.toString(),
                KEY_EXPLORE to exploreByDefault.toString(),
                KEY_EXPLORE_CAP to exploreCap.toString(),
                KEY_REWIND to rewindOnResume.toString(),
                KEY_SILENT_TAIL to silentTailEnds.toString(),
                KEY_CAPTIONS_ON to captions.on.toString(),
                KEY_CAPTION_LANGUAGE to captions.language,
                KEY_SECOND_CAPTION_LANGUAGE to secondCaptionLanguage.orEmpty(),
                KEY_INBOX_ALL to inboxAll.toString(),
                KEY_INBOX_SOURCES to inboxSources.sorted().joinToString("\n"),
                KEY_QUIET_GROUPS to quietGroups.sorted().joinToString("\n"),
                KEY_SWITCH_OFF_TARGETS to switchOffTargets.sorted().joinToString("\n"),
                KEY_YOUTUBE_ALERTS to youTubeUploadAlerts.toString(),
                KEY_PODCAST_ALERTS to podcastEpisodeAlerts.toString(),
                KEY_SOURCE_SKIPS to encodeSourceSkips(sourceSkips),
                KEY_PLAY_PLACEMENT to playPlacement.name,
                KEY_RADIO_VARIETY to radioVariety.name,
                KEY_SHUFFLE_INCLUDE_SHORTS to shuffleIncludeShorts.toString(),
                KEY_SHUFFLE_RANDOM_STARTS to shuffleRandomStarts.toString(),
                KEY_DATA_LIMIT_MB to dataLimitMb.toString(),
                KEY_TIDY_QUEUE to tidyQueue.toString(),
                KEY_TIDY_AFTER_DAYS to tidyAfterDays.toString(),
                KEY_SILENCE_MODE to silenceMode.name,
                KEY_REPEAT_MODE to repeatMode.name,
                KEY_SEND_REPORTS_HOME to sendReportsToHome.toString(),
                KEY_REPORT_GESTURE to reportGesture.toString(),
                KEY_COPY_HOME_ON_WIFI to copyHomeOnWifi.toString(),
                KEY_ASK_WHO_TALKS to askWhoTalks.toString(),
                KEY_LABELS_WHILE_CHARGING to labelsWhileCharging.toString(),
                KEY_SHARE_PLAYLISTS to sharePlaylists.toString(),
                KEY_DOWNLOAD_CHOICE to (downloadChoice?.stored ?: ASK),
                KEY_DOWNLOAD_PLACE to (downloadPlace?.stored ?: ASK),
                KEY_HOME_SERVER_BASE to homeServerBase,
                KEY_MEDIA_FILTER to mediaFilter.name,
            )
        }

        override fun restore(values: Map<String, String>) {
            val restore = SettingsRestore(values)
            restorePlayback(restore)
            restoreFeeds(restore)
            restoreDownloads(restore)
            restoreHome(restore)
            restore.report()
        }
    }

/**
 * The silenced groups under the ids they have on this phone: a group a restore makes gets a new id. One the file says
 * nothing of keeps its id, which is right in a file from before groups had theirs, restored on the phone that wrote it.
 */
internal fun Map<String, String>.withQuietGroupsAs(idsHere: Map<String, String>): Map<String, String> {
    val quiet = get(KEY_QUIET_GROUPS)?.lines()?.filter(String::isNotBlank).orEmpty()
    if (quiet.isEmpty()) return this
    Diag.log(TAG, "backup restore: ${quiet.count { it in idsHere }} of ${quiet.size} silenced group(s) found by name")
    return this + (KEY_QUIET_GROUPS to quiet.joinToString("\n") { idsHere[it] ?: it })
}

private fun AppPreferences.restorePlayback(restore: SettingsRestore) {
    restore.key(KEY_AUTOPLAY, String::flag, ::setAutoPlayNext)
    restore.key(KEY_PLAYBACK_MODE, { it.named<PlaybackMode>() }, ::setPlaybackMode)
    restore.key(KEY_SKIP, ::readSkipCategories, ::setSkipCategories)
    restore.key(KEY_WIFI_MAX, { it.toIntOrNull() }, ::setWifiMaxHeight)
    restore.key(KEY_CELLULAR_MAX, { it.toIntOrNull() }, ::setCellularMaxHeight)
    restore.key(KEY_GAPLESS, String::flag, ::setGaplessQueue)
    restore.key(KEY_REWIND, String::flag, ::setRewindOnResume)
    restore.key(KEY_SILENT_TAIL, String::flag, ::setSilentTailEnds)
    restore.anyOf(KEY_CAPTIONS_ON, KEY_CAPTION_LANGUAGE) { values ->
        val now = settings.value.captions
        setCaptions(
            CaptionChoice(
                on = values[KEY_CAPTIONS_ON]?.toBooleanStrictOrNull() ?: now.on,
                language = values[KEY_CAPTION_LANGUAGE]?.takeIf { it.isNotBlank() } ?: now.language,
            ),
        )
    }
    restore.key(KEY_SECOND_CAPTION_LANGUAGE, { Pick(it.takeIf(String::isNotBlank)) }) {
        setSecondCaptionLanguage(it.value)
    }
    restore.key(KEY_SOURCE_SKIPS, { decodeSourceSkips(it) }) { skips ->
        skips.forEach { (source, skip) -> setSourceSkips(source, skip) }
    }
    restore.key(KEY_PLAY_PLACEMENT, { it.named<PlayPlacement>() }, ::setPlayPlacement)
    restore.key(KEY_RADIO_VARIETY, { it.named<RadioVariety>() }, ::setRadioVariety)
    restore.key(KEY_SHUFFLE_INCLUDE_SHORTS, String::flag, ::setShuffleIncludeShorts)
    restore.key(KEY_SHUFFLE_RANDOM_STARTS, String::flag, ::setShuffleRandomStarts)
    restore.key(KEY_SILENCE_MODE, { it.named<SilenceMode>() }, ::setSilenceMode)
    restore.key(KEY_REPEAT_MODE, { it.named<RepeatMode>() }, ::setRepeatMode)
}

private fun AppPreferences.restoreFeeds(restore: SettingsRestore) {
    restore.key(KEY_FEED_HIDDEN, String::flag, ::setFeedHiddenUntilAsked)
    restore.key(KEY_EXPLORE, String::flag, ::setExploreByDefault)
    restore.key(KEY_EXPLORE_CAP, { it.toIntOrNull() }, ::setExploreCap)
    restore.key(KEY_INBOX_ALL, String::flag, ::setInboxAll)
    restore.key(KEY_INBOX_SOURCES, { it.lines().filter(String::isNotBlank) }) { sources ->
        sources.forEach { setInboxSource(SourceId(it), true) }
    }
    restore.key(KEY_QUIET_GROUPS, { it.lines().filter(String::isNotBlank) }) { groups ->
        groups.forEach { setGroupNotifications(it, false) }
    }
    restore.key(KEY_YOUTUBE_ALERTS, String::flag, ::setYouTubeUploadAlerts)
    restore.key(KEY_PODCAST_ALERTS, String::flag, ::setPodcastEpisodeAlerts)
    restore.key(KEY_MEDIA_FILTER, { it.named<MediaFilter>() }, ::setMediaFilter)
}

private fun AppPreferences.restoreDownloads(restore: SettingsRestore) {
    restore.key(KEY_AUTO_DOWNLOAD, String::flag, ::setAutoDownloadQueue)
    restore.key(KEY_AUTO_DOWNLOAD_WIFI, String::flag, ::setAutoDownloadWifiOnly)
    restore.key(KEY_DOWNLOAD_CHOICE, ::readDownloadChoice) { setDownloadChoice(it.value) }
    restore.key(KEY_DOWNLOAD_PLACE, ::readDownloadPlace) { place ->
        setDownloadPlace(place.value)
        if (place.value == DownloadPlace.HOME && settings.value.homeServerToken.isBlank()) {
            Diag.warn(
                TAG,
                "dewidebug backup restore: downloads are remembered as going home, but this phone is not signed " +
                    "in to the home server yet; a download sent home is refused until it signs in",
            )
        }
    }
    restore.key(KEY_DATA_LIMIT_MB, { it.atLeast(0) }, ::setDataLimitMb)
    restore.key(KEY_TIDY_QUEUE, String::flag, ::setTidyQueue)
    restore.key(KEY_TIDY_AFTER_DAYS, { it.atLeast(1) }, ::setTidyAfterDays)
}

private fun AppPreferences.restoreHome(restore: SettingsRestore) {
    restore.key(KEY_SEND_REPORTS_HOME, String::flag, ::setSendReportsToHome)
    restore.key(KEY_REPORT_GESTURE, String::flag, ::setReportGesture)
    restore.key(KEY_COPY_HOME_ON_WIFI, String::flag, ::setCopyHomeOnWifi)
    restore.key(KEY_ASK_WHO_TALKS, String::flag, ::setAskWhoTalks)
    restore.key(KEY_LABELS_WHILE_CHARGING, String::flag, ::setLabelsWhileCharging)
    restore.key(KEY_SHARE_PLAYLISTS, String::flag, ::setSharePlaylists)
    restore.key(KEY_SWITCH_OFF_TARGETS, { it.lines().filter(String::isNotBlank) }) { targets ->
        targets.forEach { setSwitchOffWhenTimerEnds(it, true) }
    }
    restore.key(KEY_HOME_SERVER_BASE, { it.trim().takeIf(String::isNotBlank) }) { base ->
        val now = settings.value
        if (base == now.homeServerBase) {
            Diag.log(
                TAG,
                "dewidebug backup restore: the backup's home server is the one this phone already uses; " +
                    "not written again, so a build's own host is never pinned by a restore",
            )
        } else {
            setHomeServer(base, now.prowlarrApiKey)
        }
        Diag.log(
            TAG,
            "dewidebug backup restore: the home server's token and Prowlarr key are never in a backup " +
                "[signedInHere=${settings.value.homeServerToken.isNotBlank()} " +
                "prowlarrKeyHere=${settings.value.prowlarrApiKey.isNotBlank()}]; " +
                "sign in to the home server again on this phone",
        )
    }
}

private class SettingsRestore(private val values: Map<String, String>) {
    private val restored = mutableListOf<String>()
    private val absent = mutableListOf<String>()
    private val skipped = mutableListOf<String>()

    fun <T : Any> key(key: String, read: (String) -> T?, apply: (T) -> Unit) {
        val raw = values[key]
        if (raw == null) {
            absent += key
            return
        }
        val value = read(raw)
        if (value == null) {
            skipped += key
            Diag.warn(
                TAG,
                "dewidebug backup restore: setting $key skipped, the backup's value " +
                    "\"${raw.take(RAW_SHOWN)}\" is not one this build can use; this phone keeps its own",
            )
            return
        }
        apply(value)
        restored += key
    }

    fun anyOf(vararg keys: String, apply: (Map<String, String>) -> Unit) {
        val present = keys.filter { it in values }
        if (present.isEmpty()) {
            absent.addAll(keys)
            return
        }
        apply(values)
        restored += present
    }

    fun report() {
        Diag.log(
            TAG,
            "dewidebug backup restore: settings restored=${restored.size} $restored; " +
                "notInThisBackup=${absent.size} $absent (this phone keeps its own); " +
                "skippedAsUnreadable=${skipped.size} $skipped",
        )
    }
}

private data class Pick<T>(val value: T)

private fun String.flag(): Boolean? = toBooleanStrictOrNull()

private fun String.atLeast(least: Int): Int? = toIntOrNull()?.takeIf { it >= least }

private inline fun <reified E : Enum<E>> String.named(): E? = enumValues<E>().firstOrNull { it.name == this }

private fun readSkipCategories(raw: String): Set<SkipCategory> =
    raw.split(",").mapNotNullTo(mutableSetOf()) { SkipCategory.fromId(it.trim()) }

private fun readDownloadChoice(raw: String): Pick<DownloadChoice?>? =
    if (raw == ASK) Pick(null) else DownloadChoice.parse(raw)?.let { Pick(it) }

private fun readDownloadPlace(raw: String): Pick<DownloadPlace?>? =
    if (raw == ASK) Pick(null) else DownloadPlace.parse(raw)?.let { Pick(it) }

private const val TAG = "backup"
private const val RAW_SHOWN = 40
private const val ASK = "ask"

private const val KEY_AUTOPLAY = "autoPlayNext"
private const val KEY_AUTO_DOWNLOAD = "autoDownloadQueue"
private const val KEY_AUTO_DOWNLOAD_WIFI = "autoDownloadWifiOnly"
private const val KEY_PLAYBACK_MODE = "playbackMode"
private const val KEY_SKIP = "skipCategories"
private const val KEY_WIFI_MAX = "wifiMaxHeight"
private const val KEY_CELLULAR_MAX = "cellularMaxHeight"
private const val KEY_FEED_HIDDEN = "feedHiddenUntilAsked"
private const val KEY_GAPLESS = "gaplessQueue"
internal const val KEY_SPEECH_GATE = "speechGate"
private const val KEY_EXPLORE = "exploreByDefault"
private const val KEY_EXPLORE_CAP = "exploreCap"
private const val KEY_REWIND = "rewindOnResume"
private const val KEY_SILENT_TAIL = "silentTailEnds"
private const val KEY_CAPTIONS_ON = "captionsOn"
private const val KEY_CAPTION_LANGUAGE = "captionLanguage"
private const val KEY_SECOND_CAPTION_LANGUAGE = "secondCaptionLanguage"
private const val KEY_INBOX_ALL = "inboxAll"
private const val KEY_QUIET_GROUPS = "quietGroups"
private const val KEY_SWITCH_OFF_TARGETS = "switchOffTargets"
private const val KEY_YOUTUBE_ALERTS = "youTubeUploadAlerts"
private const val KEY_PODCAST_ALERTS = "podcastEpisodeAlerts"
private const val KEY_INBOX_SOURCES = "inboxSources"
private const val KEY_SOURCE_SKIPS = "sourceSkips"
private const val KEY_PLAY_PLACEMENT = "playPlacement"
private const val KEY_RADIO_VARIETY = "radioVariety"
private const val KEY_SHUFFLE_INCLUDE_SHORTS = "shuffleIncludeShorts"
private const val KEY_SHUFFLE_RANDOM_STARTS = "shuffleRandomStarts"
private const val KEY_DATA_LIMIT_MB = "dataLimitMb"
private const val KEY_TIDY_QUEUE = "tidyQueue"
private const val KEY_TIDY_AFTER_DAYS = "tidyAfterDays"
private const val KEY_SILENCE_MODE = "silenceMode"
private const val KEY_REPEAT_MODE = "repeatMode"
private const val KEY_SEND_REPORTS_HOME = "sendReportsToHome"
private const val KEY_REPORT_GESTURE = "reportGesture"
private const val KEY_COPY_HOME_ON_WIFI = "copyHomeOnWifi"
private const val KEY_ASK_WHO_TALKS = "askWhoTalks"
private const val KEY_LABELS_WHILE_CHARGING = "labelsWhileCharging"
private const val KEY_SHARE_PLAYLISTS = "sharePlaylists"
private const val KEY_DOWNLOAD_CHOICE = "downloadChoice"
private const val KEY_DOWNLOAD_PLACE = "downloadPlace"
private const val KEY_HOME_SERVER_BASE = "homeServerBase"
private const val KEY_MEDIA_FILTER = "mediaFilter"
