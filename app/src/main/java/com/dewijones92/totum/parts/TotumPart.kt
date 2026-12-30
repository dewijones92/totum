package com.dewijones92.totum.parts

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.dewijones92.totum.R
import com.dewijones92.totum.bedtime.BedtimeActivity
import com.dewijones92.totum.clock.ClockActivity
import com.dewijones92.totum.dailyalarms.DailyAlarmsActivity
import com.dewijones92.totum.exsurge.ExsurgeActivity
import com.dewijones92.totum.recorder.RecorderActivity
import com.dewijones92.totum.theme.PartBlue
import com.dewijones92.totum.theme.PartGold
import com.dewijones92.totum.theme.PartGreen
import com.dewijones92.totum.theme.PartOrange
import com.dewijones92.totum.theme.PartPurple
import com.dewijones92.totum.theme.PartRed
import com.dewijones92.totum.theme.PartSand
import com.dewijones92.totum.ui.library.LibraryPage
import com.dewijones92.totum.workapps.WorkAppsQuietActivity

enum class PartPlace { GRID, CARD }

enum class UnderKidLock { SHUT, OPEN }

sealed interface PartOpens {
    data class Page(val page: LibraryPage) : PartOpens

    class Screen(val intent: (Context, PartWay) -> Intent) : PartOpens

    data object Ask : PartOpens

    data object Treat : PartOpens

    data object Browser : PartOpens
}

class PartLook(@param:DrawableRes val icon: Int, @param:DrawableRes val homeIcon: Int, val colour: Color)

enum class TotumPart(
    val key: String,
    @param:StringRes val title: Int,
    @param:StringRes val line: Int,
    val look: PartLook,
    val opens: PartOpens,
    val searchWords: String = "",
    val place: PartPlace = PartPlace.GRID,
    val underKidLock: UnderKidLock = UnderKidLock.SHUT,
) {
    CLOCK(
        "clock",
        R.string.clock_name,
        R.string.clock_tile_detail,
        PartLook(R.drawable.ic_clock, R.drawable.home_clock, PartOrange),
        PartOpens.Screen { context, _ -> ClockActivity.intent(context) },
        "timer countdown stopwatch",
        underKidLock = UnderKidLock.OPEN,
    ),
    ALARMS(
        "alarms",
        R.string.alarms_tile,
        R.string.part_alarms_line,
        PartLook(R.drawable.ic_dailyalarm, R.drawable.home_alarms, PartGold),
        PartOpens.Screen { context, _ -> DailyAlarmsActivity.intent(context) },
        "alarm wake morning reminder",
    ),
    RECORDER(
        "recorder",
        R.string.recorder_dialog_title,
        R.string.recorder_dialog_intro,
        PartLook(R.drawable.ic_recorder, R.drawable.home_recorder, PartRed),
        PartOpens.Screen { context, way -> RecorderActivity.intent(context, way.words) },
        "screen recording capture film",
    ),
    ASK(
        "ask",
        R.string.ask_title,
        R.string.ask_shortcut_long,
        PartLook(R.drawable.ic_part_ask, R.drawable.home_ask, PartPurple),
        PartOpens.Ask,
        "ai question chat find",
    ),
    PHONE_MEDIA(
        "on-this-phone",
        R.string.phone_media_title,
        R.string.phone_media_tile_detail,
        PartLook(R.drawable.ic_part_phone_media, R.drawable.home_phone_media, PartBlue),
        PartOpens.Page(LibraryPage.PHONE_MEDIA),
        "files gallery photos videos music",
    ),
    KARAOKE(
        "karaoke",
        R.string.karaoke_title,
        R.string.karaoke_tile_detail,
        PartLook(R.drawable.ic_part_karaoke, R.drawable.home_karaoke, PartPurple),
        PartOpens.Page(LibraryPage.KARAOKE),
        "sing songs words",
    ),
    JELLYFIN(
        "jellyfin",
        R.string.library_jellyfin,
        R.string.library_jellyfin_detail,
        PartLook(R.drawable.ic_part_jellyfin, R.drawable.home_jellyfin, PartBlue),
        PartOpens.Page(LibraryPage.JELLYFIN),
        "films shows home server",
    ),
    TRIP(
        "trip",
        R.string.trip_title,
        R.string.trip_tile_off,
        PartLook(R.drawable.ic_part_trip, R.drawable.home_trip, PartGreen),
        PartOpens.Page(LibraryPage.TRIP),
        "travel leaving download journey",
    ),
    LONG_ONES(
        "long-ones",
        R.string.longones_title,
        R.string.longones_tile_blurb,
        PartLook(R.drawable.ic_part_long_ones, R.drawable.home_long_ones, PartGreen),
        PartOpens.Page(LibraryPage.LONG_ONES),
        "long videos",
    ),
    NEW_FROM_PHONES(
        "new-from-my-devices",
        R.string.inbox_title,
        R.string.inbox_tile_blurb,
        PartLook(R.drawable.ic_part_new_from_phones, R.drawable.home_new_from_phones, PartOrange),
        PartOpens.Page(LibraryPage.NEW_FROM_PHONES),
        "inbox sent received phone tablet",
    ),
    PLAYLISTS(
        "playlists",
        R.string.playlists_title,
        R.string.part_playlists_line,
        PartLook(R.drawable.ic_part_playlists, R.drawable.home_playlists, PartBlue),
        PartOpens.Page(LibraryPage.PLAYLISTS),
        "lists",
    ),
    SUBSCRIPTIONS(
        "subscriptions",
        R.string.all_subscriptions_title,
        R.string.part_subscriptions_line,
        PartLook(R.drawable.ic_part_subscriptions, R.drawable.home_subscriptions, PartRed),
        PartOpens.Page(LibraryPage.SUBSCRIPTIONS),
        "channels shows podcasts follow",
    ),
    STARRED(
        "starred",
        R.string.library_starred,
        R.string.part_starred_line,
        PartLook(R.drawable.ic_part_starred, R.drawable.home_starred, PartGold),
        PartOpens.Page(LibraryPage.STARRED),
        "favourites star",
    ),
    HISTORY(
        "history",
        R.string.history_title,
        R.string.part_history_line,
        PartLook(R.drawable.ic_part_history, R.drawable.home_history, PartSand),
        PartOpens.Page(LibraryPage.HISTORY),
        "played before watched heard",
    ),
    STATS(
        "stats",
        R.string.stats_tile,
        R.string.part_stats_line,
        PartLook(R.drawable.ic_part_stats, R.drawable.home_stats, PartGreen),
        PartOpens.Page(LibraryPage.STATS),
        "statistics numbers time listened charts",
    ),
    PHONE_USE(
        "phone-use",
        R.string.phone_use_name,
        R.string.part_phone_use_line,
        PartLook(R.drawable.ic_phone_use, R.drawable.home_phone_use, PartPurple),
        PartOpens.Page(LibraryPage.PHONE_USE),
        "unlock screen time",
    ),
    WORK_APPS(
        "work-apps",
        R.string.work_apps_name,
        R.string.part_work_apps_line,
        PartLook(R.drawable.ic_part_work_apps, R.drawable.home_work_apps, PartSand),
        PartOpens.Screen { context, way -> WorkAppsQuietActivity.intent(context, way.words) },
        "notifications quiet",
    ),
    BEDTIME(
        "bedtime",
        R.string.bedtime_name,
        R.string.part_bedtime_line,
        PartLook(R.drawable.ic_part_bedtime, R.drawable.home_bedtime, PartBlue),
        PartOpens.Screen { context, way -> BedtimeActivity.intent(context, way.words) },
        "sleep night",
    ),
    EXSURGE(
        "exsurge",
        R.string.exsurge_name,
        R.string.part_exsurge_line,
        PartLook(R.drawable.ic_part_exsurge, R.drawable.home_exsurge, PartGold),
        PartOpens.Screen { context, way -> ExsurgeActivity.intent(context, way.words, backToTotum = false) },
        "stand up walk study",
    ),
    ACCOUNT(
        "account",
        R.string.destination_account,
        R.string.part_account_line,
        PartLook(R.drawable.ic_part_account, R.drawable.home_account, PartSand),
        PartOpens.Page(LibraryPage.ACCOUNT),
        "sign in settings",
    ),
    WHATS_NEW(
        "whats-new",
        R.string.whats_new_page,
        R.string.whats_new_line,
        PartLook(R.drawable.ic_part_whats_new, R.drawable.home_whats_new, PartRed),
        PartOpens.Page(LibraryPage.WHATS_NEW),
        "news changes update version",
    ),
    DOWNLOADS(
        "downloads",
        R.string.library_downloads,
        R.string.part_downloads_line,
        PartLook(R.drawable.ic_part_downloads, R.drawable.home_downloads, PartGreen),
        PartOpens.Page(LibraryPage.DOWNLOADS),
        "offline saved storage",
        PartPlace.CARD,
    ),
    KID_TV(
        "kid-tv",
        R.string.kidtv_title,
        R.string.part_kid_tv_line,
        PartLook(R.drawable.ic_part_kid_tv, R.drawable.home_kid_tv, PartRed),
        PartOpens.Page(LibraryPage.KID_TV),
        "television cast",
        PartPlace.CARD,
    ),
    TREAT(
        "treat",
        R.string.treat_title,
        R.string.part_treat_line,
        PartLook(R.drawable.ic_part_treat, R.drawable.home_treat, PartPurple),
        PartOpens.Treat,
        "television tv",
        PartPlace.CARD,
    ),
    BROWSER(
        "browser",
        R.string.browser_tile,
        R.string.part_browser_line,
        PartLook(R.drawable.ic_part_browser, R.drawable.home_browser, PartBlue),
        PartOpens.Browser,
        "web internet page site ad blocker ublock",
        PartPlace.CARD,
    ),
    KIDS_CORNER(
        "kids-corner",
        R.string.kids_title,
        R.string.kids_tile_detail,
        PartLook(R.drawable.ic_part_kids_corner, R.drawable.home_kids_corner, PartOrange),
        PartOpens.Page(LibraryPage.KIDS_CORNER),
        "games play learn",
        PartPlace.CARD,
        UnderKidLock.OPEN,
    ),
    ;

    companion object {
        fun of(key: String?): TotumPart? = entries.firstOrNull { it.key == key }

        fun of(page: LibraryPage): TotumPart? =
            entries.firstOrNull { (it.opens as? PartOpens.Page)?.page == page }
    }
}

internal fun Resources.nameOf(part: TotumPart): String =
    getString(part.title).dropWhile { !it.isLetterOrDigit() }
