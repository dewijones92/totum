package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.data.ask.state.AppState
import com.dewijones92.totum.data.ask.state.AppStateBuilder
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.ask.state.DownloadRow
import com.dewijones92.totum.data.ask.state.EventRow
import com.dewijones92.totum.data.ask.state.ItemRow
import com.dewijones92.totum.data.ask.state.ListenRow
import com.dewijones92.totum.data.ask.state.PlaylistRow
import com.dewijones92.totum.data.ask.state.ProgressRow
import com.dewijones92.totum.data.ask.state.StatRow
import com.dewijones92.totum.data.ask.state.StateJson
import com.dewijones92.totum.data.ask.state.StateScrubber
import com.dewijones92.totum.data.ask.state.SubscriptionRow
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupCodec
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.BackupPlaylist
import com.dewijones92.totum.data.backup.BackupProgress
import com.dewijones92.totum.data.backup.BackupReadResult
import com.dewijones92.totum.data.backup.BackupSubscription
import com.dewijones92.totum.data.backup.toBackup
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

public object StateDump {

    public const val FORMAT: Int = 1
    public const val KIND: String = "totum-state-dump"

    public val CREDENTIAL_FILES: List<String> = listOf(
        "youtube_account",
        "totum_visitor",
        "totum_screen",
        "totum_drive_backup",
        "google_photos_auth",
        "totum_airplay_credentials",
        "totum_test_holds",
        "totum_diagnostics",
        "totum_home_sign_in",
    )

    /** The files a dump carries. One in neither list is left out; `EveryPreferenceFileIsClassifiedTest` names it. */
    public val KEPT_FILES: Set<String> = setOf(
        "bedtime_sleep_timer",
        "daily_alarms",
        "exsurge",
        "phone_media",
        "phone_use",
        "recorder-choices",
        "recorder-taps",
        "totum_alarm_herald",
        "totum_cast_codec_refusals",
        "totum_decode_limits",
        "totum_download_locks",
        "totum_exsurge_nudge",
        "totum_gesture_lock",
        "totum_google_photos_pick",
        "totum_handed_off_home",
        "totum_home_lan",
        "totum_kept_at_home",
        "totum_kid_tv",
        "totum_mobile_data",
        "totum_moving_home",
        "totum_moving_to_phone",
        "totum_opened_reports",
        "totum_pending_download_deletes",
        "totum_periodic_jobs",
        "totum_phone_identity",
        "totum_pi_play_cursor",
        "totum_pins",
        "totum_play_on",
        "totum_play_trail",
        "totum_playback_speed",
        "totum_queue_place",
        "totum_recent_actions",
        "totum_search_history",
        "totum_settings",
        "totum_tab_seen",
        "totum_target_colours",
        "totum_treat",
        "totum_trip_mode",
        "totum_volume_boost",
        "whats_new",
        "work_apps_quiet",
        "work_apps_snoozed",
    )

    /** One file for each kind of news, so the names are only known by how they begin. */
    private const val SEEN_FILES = "totum_seen_"

    public class Built(
        public val gzipped: ByteArray,
        public val counts: Map<String, Int>,
        public val keptFiles: Int,
        public val skippedFiles: List<String>,
        public val unclassifiedFiles: List<String>,
        public val droppedKeys: Int,
        public val redactedValues: Int,
    )

    /** Told how a build goes. [everyRow] is called for each row, and stops the build when it throws. */
    public interface Watch {
        public fun stage(name: String)

        public fun everyRow()
    }

    private object NoWatch : Watch {
        override fun stage(name: String) = Unit

        override fun everyRow() = Unit
    }

    /**
     * The dump is written straight into gzip, a row at a time (ADR 266). What it holds is what [BackupCodec.encode],
     * [AppStateBuilder.build] and the preferences give when they are cleaned as one tree.
     */
    public fun build(
        given: AppStateInputs,
        preferences: Map<String, Map<String, Any?>>,
        installId: String = "",
        watch: Watch = NoWatch,
    ): Built {
        val (known, unknown) = preferences.entries.partition { (file, _) -> isClassified(file) }
        val (skipped, kept) = known.partition { (file, _) -> isCredentialFile(file) }
        val credentials = skipped.flatMap { it.value.values }.filterIsInstance<String>()
        val inputs = given.copy(secrets = given.secrets + credentials)
        watch.stage("rows")
        val gathered = AppStateBuilder.gather(inputs, watch::everyRow)
        val redactor = ReportRedactor(inputs.secrets, inputs.hosts, keepIdentifiers = true)
        val once = StateScrubber(redactor)
        val ofBackup = StateScrubber(redactor, first = BackupCodec::withoutLegacyToken)
        val ofState = StateScrubber(redactor, times = 2)
        val packed = ByteArrayOutputStream()
        BufferedOutputStream(GZIPOutputStream(packed)).use { out ->
            JsonStream(out).whole {
                field("format", JsonPrimitive(FORMAT))
                field("kind", JsonPrimitive(KIND))
                field("takenAtMs", JsonPrimitive(inputs.nowMs))
                field("appVersion", once.clean(JsonPrimitive(inputs.appVersion)))
                field("installId", once.clean(JsonPrimitive(installId)))
                watch.stage("backup")
                inside("backup") { backup(inputs, ofBackup, watch) }
                watch.stage("state")
                inside("state") { state(gathered.state, ofState, watch) }
                watch.stage("preferences")
                inside("preferences") {
                    kept.sortedBy { it.key }.filter { (file, _) -> once.keeps(file) }.forEach { (file, values) ->
                        watch.everyRow()
                        field(file, once.clean(fileJson(values)))
                    }
                }
            }
        }
        val scrubbers = listOf(once, ofBackup, ofState)
        return Built(
            gzipped = packed.toByteArray(),
            counts = gathered.counts,
            keptFiles = kept.count { !ReportRedactor.isSecretKey(it.key) },
            skippedFiles = skipped.map { it.key }.sorted(),
            unclassifiedFiles = unknown.map { it.key }.sorted(),
            droppedKeys = scrubbers.sumOf { it.droppedKeys },
            redactedValues = scrubbers.sumOf { it.redactedValues },
        )
    }

    /** The long lists go a row at a time; any other field, also one added later, goes whole. */
    private fun JsonStream.backup(inputs: AppStateInputs, scrubber: StateScrubber, watch: Watch) {
        val backup = inputs.backup
        fun <T> rowsOf(items: Sequence<T>, serializer: SerializationStrategy<T>) = items.map {
            watch.everyRow()
            scrubber.clean(BackupCodec.elementOf(serializer, it))
        }
        val lists = mapOf(
            "subscriptions" to rowsOf(backup.subscriptions.asSequence(), BackupSubscription.serializer()),
            "playlists" to rowsOf(backup.playlists.asSequence(), BackupPlaylist.serializer()),
            "history" to rowsOf(backup.history.asSequence(), BackupItem.serializer()),
            "queue" to rowsOf(inputs.queue.entries.asSequence().map { it.item.toBackup() }, BackupItem.serializer()),
            "progress" to rowsOf(backup.progress.asSequence(), BackupProgress.serializer()),
        )
        val rest = backup.copy(
            subscriptions = emptyList(),
            playlists = emptyList(),
            history = emptyList(),
            queue = emptyList(),
            progress = emptyList(),
        )
        fieldsOf(BackupCodec.elementOf(Backup.serializer(), rest), lists, scrubber)
    }

    private fun JsonStream.state(state: AppState, scrubber: StateScrubber, watch: Watch) {
        fun <T> rowsOf(items: List<T>, serializer: SerializationStrategy<T>) = items.asSequence().map {
            watch.everyRow()
            scrubber.clean(StateJson.encodeToJsonElement(serializer, it))
        }
        val lists = mapOf(
            "history" to rowsOf(state.history, ItemRow.serializer()),
            "playlists" to rowsOf(state.playlists, PlaylistRow.serializer()),
            "subscriptions" to rowsOf(state.subscriptions, SubscriptionRow.serializer()),
            "downloads" to rowsOf(state.downloads, DownloadRow.serializer()),
            "progress" to rowsOf(state.progress, ProgressRow.serializer()),
            "listens" to rowsOf(state.listens, ListenRow.serializer()),
            "otherStats" to rowsOf(state.otherStats, StatRow.serializer()),
            "events" to rowsOf(state.events, EventRow.serializer()),
        )
        val queued = mapOf("items" to rowsOf(state.queue.items, ItemRow.serializer()))
        val rest = state.copy(
            queue = state.queue.copy(items = emptyList()),
            history = emptyList(),
            playlists = emptyList(),
            subscriptions = emptyList(),
            downloads = emptyList(),
            progress = emptyList(),
            listens = emptyList(),
            otherStats = emptyList(),
            events = emptyList(),
        )
        val fields = StateJson.encodeToJsonElement(AppState.serializer(), rest) as JsonObject
        fields.forEach { (name, value) ->
            if (name == "queue") {
                inside(name) { fieldsOf(value, queued, scrubber) }
            } else {
                fieldsOf(JsonObject(mapOf(name to value)), lists, scrubber)
            }
        }
    }

    private fun JsonStream.fieldsOf(
        rest: JsonElement,
        lists: Map<String, Sequence<JsonElement>>,
        scrubber: StateScrubber,
    ) = (rest as JsonObject).forEach { (name, value) ->
        val list = lists[name]
        when {
            list != null -> rows(name, list)
            scrubber.keeps(name) -> field(name, scrubber.clean(value))
        }
    }

    public fun unpack(gzipped: ByteArray): JsonObject =
        GZIPInputStream(ByteArrayInputStream(gzipped)).use { it.readBytes() }
            .toString(Charsets.UTF_8)
            .let { StateJson.parseToJsonElement(it) as JsonObject }

    public fun packText(text: String): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) } }
            .toByteArray()

    public fun backupOf(dump: JsonObject): Backup? {
        val section = dump["backup"] ?: return null
        return (BackupCodec.decode(section.toString()) as? BackupReadResult.Ok)?.backup
    }

    public fun isClassified(file: String): Boolean =
        isCredentialFile(file) || file in KEPT_FILES || file.startsWith(SEEN_FILES)

    private fun isCredentialFile(name: String): Boolean =
        CREDENTIAL_FILES.any { name == it || name.startsWith("${it}_") }

    private fun fileJson(values: Map<String, Any?>): JsonObject =
        JsonObject(values.toSortedMap().mapValues { (key, value) -> valueJson(key, value) })

    private fun valueJson(key: String, value: Any?): JsonElement = when (value) {
        null -> JsonPrimitive(null as String?)
        is String -> AppStateBuilder.settings(mapOf(key to value))[key] ?: JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Collection<*> -> JsonArray(value.map { JsonPrimitive(it.toString()) }.sortedBy { it.content })
        else -> JsonPrimitive(value.toString())
    }
}
