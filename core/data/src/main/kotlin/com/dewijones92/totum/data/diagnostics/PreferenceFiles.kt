package com.dewijones92.totum.data.diagnostics

/** Which of the app's preference files a [StateDump] carries. */
public object PreferenceFiles {

    public val CREDENTIALS: List<String> = listOf(
        "youtube_account",
        "totum_visitor",
        "totum_screen",
        "totum_drive_backup",
        "google_photos_auth",
        "totum_airplay_credentials",
        "totum_paired_tvs",
        "totum_test_holds",
        "totum_diagnostics",
        "totum_home_sign_in",
        "totum_kids_progress",
        "totum_kids_voyage",
        "totum_karaoke",
        "totum_clock",
        "totum_my_devices",
        "totum_family",
    )

    /** The files a dump carries. One in neither list is left out; `EveryPreferenceFileIsClassifiedTest` names it. */
    public val KEPT: Set<String> = setOf(
        "bedtime_sleep_timer",
        "companion_asset_prompts",
        "daily_alarms",
        "exsurge",
        "phone_media",
        "phone_use",
        "recorder-choices",
        "recorder-taps",
        "totum_alarm_herald",
        "totum_cast_codec_refusals",
        "totum_cast_sending_memory",
        "totum_decode_limits",
        "totum_device_places",
        "totum_download_locks",
        "totum_exsurge_nudge",
        "totum_gesture_lock",
        "totum_google_photos_pick",
        "totum_handed_off_home",
        "totum_home_lan",
        "totum_jellyfin_unsent",
        "totum_kept_at_home",
        "totum_kid_tv",
        "totum_kids_corner",
        "totum_mobile_data",
        "totum_moving_home",
        "totum_moving_to_phone",
        "totum_opened_reports",
        "totum_over_a_pin",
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
        "totum_sending_card",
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
    private const val SEEN = "totum_seen_"

    public fun isClassified(file: String): Boolean = isCredential(file) || file in KEPT || file.startsWith(SEEN)

    public fun isCredential(file: String): Boolean = CREDENTIALS.any { file == it || file.startsWith("${it}_") }
}
