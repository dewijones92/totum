package com.dewijones92.totum.groups

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.WorkerParameters
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.iPlayerUrl
import com.dewijones92.totum.jobs.BackgroundCheck
import com.dewijones92.totum.jobs.JobOutcome
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.jobs.PeriodicJob
import com.dewijones92.totum.live.LiveNoticeLabels
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind
import com.dewijones92.totum.notifications.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Duration

class FileGroupNewsStore(private val file: File) : GroupNewsStore {
    override suspend fun load(): Map<String, GroupNewsState> = withContext(Dispatchers.IO) {
        if (!file.exists()) emptyMap() else json.decodeFromString(serializer, file.readText())
    }

    override suspend fun save(states: Map<String, GroupNewsState>): Unit = withContext(Dispatchers.IO) {
        runCatching { file.writeTextReplacing(json.encodeToString(serializer, states)) }
            .onFailure { Diag.warn(TAG, "group news could not be saved; kept the old one", it) }
        Unit
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val serializer = MapSerializer(String.serializer(), GroupNewsState.serializer())
    }
}

class GroupNewsNotifier(private val context: Context, private val labels: LiveNoticeLabels) {
    fun notify(group: SourceGroup, item: MediaItem): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Diag.log(TAG, "not notifying \"${item.title}\": notifications are not allowed")
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.group_news_channel),
                NotificationManager.IMPORTANCE_DEFAULT
            ),
        )
        val watch = item.mediaUrl?.takeIf { it.youTubeVideoId() != null }
        val iPlayer = item.iPlayerUrl
        val intent = when {
            iPlayer != null -> Intent(Intent.ACTION_VIEW, iPlayer.value.toUri())
            watch != null -> Intent(Intent.ACTION_VIEW, watch.value.toUri(), context, MainActivity::class.java)
            else -> Intent(context, MainActivity::class.java)
        }
        val opens = when {
            iPlayer != null -> "the episode on iPlayer"
            watch != null -> "the video"
            else -> "the app"
        }
        Diag.log(TAG, "notification for \"${item.title}\" opens $opens")
        val key = NoticeKey(NoticeKind.GROUP_NEWS, item.id.value)
        val open = PendingIntent.getActivity(
            context,
            key.kind.code,
            key.identify(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_new_content)
            .setContentTitle(context.getString(R.string.group_news_title, item.author ?: group.name))
            .setContentText(labels.titled(item))
            .setSubText(group.name)
            .setStyle(NotificationCompat.BigTextStyle().bigText(labels.titled(item)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setGroup("group-news:${group.id.value}")
            .build()
        return runCatching { NotificationManagerCompat.from(context).post(key, notification) }
            .onFailure { Diag.warn(TAG, "the notification for \"${item.title}\" could not be posted", it) }
            .isSuccess
    }

    private companion object {
        const val CHANNEL = "group_news"
    }
}

class GroupNewsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        return JOB.run(container.lastRuns) {
            JobOutcome.Done(container.groupNews.check(container.sourceGroupStore.observeGroups().first()).inWords())
        }
    }

    companion object {
        private val JOB = PeriodicJob(
            BackgroundCheck.GROUP_NEWS.job,
            Duration.ofMinutes(60),
            NetworkType.CONNECTED,
            skipsUnderInstrumentation = true,
        )

        fun schedule(context: Context) = JOB.schedule(context, GroupNewsWorker::class.java)
    }
}

internal fun LastRuns.groupsOnOpening(found: GroupNewsFound) =
    lookedOnOpening(BackgroundCheck.GROUP_NEWS.job, found.inWords(), isNew = found.new.isNotEmpty())

private const val TAG = "group"
