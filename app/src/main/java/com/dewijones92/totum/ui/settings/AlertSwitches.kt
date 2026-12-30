package com.dewijones92.totum.ui.settings

import android.Manifest
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dewijones92.totum.R
import com.dewijones92.totum.notifications.NewContentNotifier
import com.dewijones92.totum.notifications.NoticeRefusal
import com.dewijones92.totum.notifications.noticeRefusal
import com.dewijones92.totum.notifications.openNoticeKind
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.ui.common.rememberAskOrOpenSettings

internal const val ALERTS_REFUSED_TAG = "alerts-refused"

/** The switches for new uploads and new episodes, and below them whether Android lets those through at all. */
@Composable
internal fun AlertSwitches(settings: AppPreferences.Settings, prefs: AppPreferences) {
    val context = LocalContext.current
    AlertSwitches(settings, prefs) { context.noticeRefusal(NewContentNotifier.CHANNEL_ID) }
}

@Composable
internal fun AlertSwitches(settings: AppPreferences.Settings, prefs: AppPreferences, refusal: () -> NoticeRefusal?) {
    AnchoredRow(SettingsRow.YOUTUBE_ALERTS) {
        SwitchRow(
            label = stringResource(R.string.settings_youtube_alerts),
            summary = stringResource(R.string.settings_youtube_alerts_summary),
            checked = settings.youTubeUploadAlerts,
            onCheckedChange = prefs::setYouTubeUploadAlerts,
        )
    }
    AnchoredRow(SettingsRow.PODCAST_ALERTS) {
        SwitchRow(
            label = stringResource(R.string.settings_podcast_alerts),
            summary = stringResource(R.string.settings_podcast_alerts_summary),
            checked = settings.podcastEpisodeAlerts,
            onCheckedChange = prefs::setPodcastEpisodeAlerts,
        )
    }
    if (settings.youTubeUploadAlerts || settings.podcastEpisodeAlerts) AlertsRefused(refusal)
}

/** Looked at again each time the page comes back, because the answer is changed in Android's settings. */
@Composable
private fun AlertsRefused(look: () -> NoticeRefusal?) {
    val context = LocalContext.current
    var refusal by remember { mutableStateOf<NoticeRefusal?>(null) }
    LifecycleResumeEffect(Unit) {
        refusal = look()
        onPauseOrDispose { }
    }
    val ask = rememberAskOrOpenSettings(Manifest.permission.POST_NOTIFICATIONS) { refusal = look() }
    val why = refusal ?: return
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).testTag(ALERTS_REFUSED_TAG)) {
        Text(
            text = when (why) {
                NoticeRefusal.ALL_OF_THEM -> stringResource(R.string.alerts_refused_all)
                NoticeRefusal.THIS_KIND ->
                    stringResource(R.string.alerts_refused_kind, stringResource(R.string.new_content_channel_name))
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(
            onClick = {
                when (why) {
                    NoticeRefusal.ALL_OF_THEM -> ask()
                    NoticeRefusal.THIS_KIND -> context.openNoticeKind(NewContentNotifier.CHANNEL_ID)
                }
            },
        ) { Text(stringResource(R.string.alerts_refused_allow)) }
    }
}
