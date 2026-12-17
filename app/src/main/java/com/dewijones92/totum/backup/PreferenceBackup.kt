package com.dewijones92.totum.backup

import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.sponsorblock.SkipCategory
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.decodeSourceSkips
import com.dewijones92.totum.domain.encodeSourceSkips
import com.dewijones92.totum.playback.CaptionChoice
import com.dewijones92.totum.playback.SpeechGate
import com.dewijones92.totum.settings.AppPreferences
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
                KEY_SPEECH_GATE to speechGate.name,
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
                KEY_SHUFFLE_INCLUDE_SHORTS to shuffleIncludeShorts.toString(),
                KEY_SHUFFLE_RANDOM_STARTS to shuffleRandomStarts.toString(),
            )
        }

        override fun restore(values: Map<String, String>) {
            values[KEY_AUTOPLAY]?.toBooleanStrictOrNull()?.let(::setAutoPlayNext)
            values[KEY_AUTO_DOWNLOAD]?.toBooleanStrictOrNull()?.let(::setAutoDownloadQueue)
            values[KEY_AUTO_DOWNLOAD_WIFI]?.toBooleanStrictOrNull()?.let(::setAutoDownloadWifiOnly)
            values[KEY_PLAYBACK_MODE]
                ?.let { name -> runCatching { PlaybackMode.valueOf(name) }.getOrNull() }
                ?.let(::setPlaybackMode)
            values[KEY_SKIP]?.let { raw ->
                setSkipCategories(raw.split(",").mapNotNullTo(mutableSetOf()) { SkipCategory.fromId(it.trim()) })
            }
            values[KEY_WIFI_MAX]?.toIntOrNull()?.let(::setWifiMaxHeight)
            values[KEY_CELLULAR_MAX]?.toIntOrNull()?.let(::setCellularMaxHeight)
            values[KEY_FEED_HIDDEN]?.toBooleanStrictOrNull()?.let(::setFeedHiddenUntilAsked)
            values[KEY_GAPLESS]?.toBooleanStrictOrNull()?.let(::setGaplessQueue)
            values[KEY_SPEECH_GATE]?.let { setSpeechGate(SpeechGate.fromStoredName(it)) }
            values[KEY_EXPLORE]?.toBooleanStrictOrNull()?.let(::setExploreByDefault)
            values[KEY_EXPLORE_CAP]?.toIntOrNull()?.let(::setExploreCap)
            values[KEY_REWIND]?.toBooleanStrictOrNull()?.let(::setRewindOnResume)
            values[KEY_SILENT_TAIL]?.toBooleanStrictOrNull()?.let(::setSilentTailEnds)
            if (values.containsKey(KEY_CAPTIONS_ON) || values.containsKey(KEY_CAPTION_LANGUAGE)) {
                val now = settings.value.captions
                setCaptions(
                    CaptionChoice(
                        on = values[KEY_CAPTIONS_ON]?.toBooleanStrictOrNull() ?: now.on,
                        language = values[KEY_CAPTION_LANGUAGE]?.takeIf { it.isNotBlank() } ?: now.language,
                    ),
                )
            }
            values[KEY_SECOND_CAPTION_LANGUAGE]?.let { setSecondCaptionLanguage(it.takeIf(String::isNotBlank)) }
            values[KEY_INBOX_ALL]?.toBooleanStrictOrNull()?.let(::setInboxAll)
            values[KEY_INBOX_SOURCES]?.lines()?.filter { it.isNotBlank() }?.forEach {
                setInboxSource(
                    SourceId(it),
                    true
                )
            }
            values[KEY_QUIET_GROUPS]?.lines()?.filter { it.isNotBlank() }?.forEach { setGroupNotifications(it, false) }
            values[KEY_SWITCH_OFF_TARGETS]?.lines()?.filter { it.isNotBlank() }?.forEach {
                setSwitchOffWhenTimerEnds(it, true)
            }
            values[KEY_YOUTUBE_ALERTS]?.toBooleanStrictOrNull()?.let(::setYouTubeUploadAlerts)
            values[KEY_PODCAST_ALERTS]?.toBooleanStrictOrNull()?.let(::setPodcastEpisodeAlerts)
            values[KEY_SOURCE_SKIPS]?.let(
                ::decodeSourceSkips
            )?.forEach { (source, skips) -> setSourceSkips(source, skips) }
            values[KEY_PLAY_PLACEMENT]
                ?.let { name -> PlayPlacement.entries.firstOrNull { it.name == name } }
                ?.let(::setPlayPlacement)
            values[KEY_SHUFFLE_INCLUDE_SHORTS]?.toBooleanStrictOrNull()?.let(::setShuffleIncludeShorts)
            values[KEY_SHUFFLE_RANDOM_STARTS]?.toBooleanStrictOrNull()?.let(::setShuffleRandomStarts)
        }
    }

private const val KEY_AUTOPLAY = "autoPlayNext"
private const val KEY_AUTO_DOWNLOAD = "autoDownloadQueue"
private const val KEY_AUTO_DOWNLOAD_WIFI = "autoDownloadWifiOnly"
private const val KEY_PLAYBACK_MODE = "playbackMode"
private const val KEY_SKIP = "skipCategories"
private const val KEY_WIFI_MAX = "wifiMaxHeight"
private const val KEY_CELLULAR_MAX = "cellularMaxHeight"
private const val KEY_FEED_HIDDEN = "feedHiddenUntilAsked"
private const val KEY_GAPLESS = "gaplessQueue"
private const val KEY_SPEECH_GATE = "speechGate"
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
private const val KEY_SHUFFLE_INCLUDE_SHORTS = "shuffleIncludeShorts"
private const val KEY_SHUFFLE_RANDOM_STARTS = "shuffleRandomStarts"
