package com.dewijones92.totum.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.exsurge.BreakOutcome
import com.dewijones92.totum.exsurge.OutcomeKind
import com.dewijones92.totum.stats.AlarmTotals
import com.dewijones92.totum.stats.Bar
import com.dewijones92.totum.stats.BreakKind
import com.dewijones92.totum.stats.BreakRecord
import com.dewijones92.totum.stats.DayQuality
import com.dewijones92.totum.stats.ExsurgeTotals
import com.dewijones92.totum.stats.ListenTotals
import com.dewijones92.totum.stats.NudgeTotals
import com.dewijones92.totum.stats.Period
import com.dewijones92.totum.stats.PhoneToday
import com.dewijones92.totum.stats.PhoneTrend
import com.dewijones92.totum.stats.StatEvent
import com.dewijones92.totum.stats.Streaks
import com.dewijones92.totum.stats.TargetMinutes
import com.dewijones92.totum.stats.TopEntry
import com.dewijones92.totum.stats.TopKind
import com.dewijones92.totum.stats.UnlockNudgeTotals
import com.dewijones92.totum.stats.UnlockRow
import com.dewijones92.totum.stats.UseTotals
import com.dewijones92.totum.stats.alarmTotals
import com.dewijones92.totum.stats.bars
import com.dewijones92.totum.stats.exsurgeTotals
import com.dewijones92.totum.stats.firstApps
import com.dewijones92.totum.stats.forApp
import com.dewijones92.totum.stats.forTop
import com.dewijones92.totum.stats.heatmap
import com.dewijones92.totum.stats.inBar
import com.dewijones92.totum.stats.nudgeTotals
import com.dewijones92.totum.stats.phoneToday
import com.dewijones92.totum.stats.phoneTrend
import com.dewijones92.totum.stats.playQuality
import com.dewijones92.totum.stats.since
import com.dewijones92.totum.stats.streaks
import com.dewijones92.totum.stats.targetTime
import com.dewijones92.totum.stats.top
import com.dewijones92.totum.stats.totals
import com.dewijones92.totum.stats.unlockNudgeTotals
import com.dewijones92.totum.stats.unlockRows
import com.dewijones92.totum.stats.useTotals
import com.dewijones92.totum.stats.within
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class StatsViewModel(
    private val load: suspend () -> List<StatEvent>,
    private val breaks: () -> List<BreakRecord>,
    private val exsurgeOn: () -> Boolean,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val computation: CoroutineDispatcher = Dispatchers.Default,
    private val phoneAccess: () -> Boolean = { true },
    private val screenOnNow: () -> Boolean = { true },
    private val phoneReadUntil: () -> Instant? = { null },
    private val appLabel: (String) -> String = { it },
) : ViewModel() {
    private var showing: Job? = null

    data class Page(
        val period: Period,
        val totals: ListenTotals,
        val bars: List<Bar>,
        val streaks: Streaks,
        val top: Map<TopKind, List<TopEntry>>,
        val heatmap: List<List<Long>>,
        val exsurge: ExsurgeTotals,
        val nudges: NudgeTotals,
        val alarms: AlarmTotals,
        val use: UseTotals,
        val phone: PhonePage,
        val playQuality: List<DayQuality>,
        val tvTime: List<TargetMinutes>,
    )

    data class PhonePage(
        val accessGranted: Boolean,
        val readUntil: Instant?,
        val today: PhoneToday,
        val trend: PhoneTrend,
        val firstApps: List<TopEntry>,
        val nudges: UnlockNudgeTotals,
    )

    data class Detail(
        val title: String,
        val listens: List<StatEvent.Listen>,
        val unlocks: List<UnlockRow>? = null,
    )

    private var events: List<StatEvent> = emptyList()
    private val _page = MutableStateFlow<Page?>(null)
    val page: StateFlow<Page?> = _page.asStateFlow()
    private var phoneTrendDays = DEFAULT_TREND_DAYS
    private val _detail = MutableStateFlow<Detail?>(null)
    val detail: StateFlow<Detail?> = _detail.asStateFlow()

    fun reload() {
        viewModelScope.launch {
            events = withContext(computation) { load().withEachPlayOnce() }
            show(_page.value?.period ?: Period.WEEK)
        }
    }

    fun showPhoneTrend(days: Int) {
        phoneTrendDays = days
        show(_page.value?.period ?: Period.WEEK)
    }

    fun show(period: Period) {
        showing?.cancel()
        showing = viewModelScope.launch { _page.value = withContext(computation) { pageFor(period) } }
    }

    private fun pageFor(period: Period): Page {
        val at = now()
        val listens = events.filterIsInstance<StatEvent.Listen>()
        val inPeriod = listens.within(period, at, zone())
        val since = period.since(at, zone())?.toEpochMilli()
        return Page(
            period = period,
            totals = totals(inPeriod),
            bars = bars(inPeriod, period, at, zone()),
            streaks = streaks(listens, at.atZone(zone()).toLocalDate(), zone()),
            top = TopKind.entries.associateWith { top(inPeriod, it) },
            heatmap = heatmap(inPeriod, zone()),
            exsurge = exsurgeTotals(breaks(), events, since, at.toEpochMilli(), exsurgeOn()),
            nudges = nudgeTotals(events, since),
            alarms = alarmTotals(events, since),
            use = useTotals(events, since),
            phone = phonePage(at),
            playQuality = playQuality(events, today(at), PLAY_QUALITY_DAYS, zone()),
            tvTime = targetTime(events, today(at), zone()),
        ).also {
            Diag.log("stats", "showing $period: ${inPeriod.size} listen(s) of ${listens.size}, ${events.size} event(s)")
        }
    }

    private fun today(at: Instant): LocalDate = at.atZone(zone()).toLocalDate()

    private fun phonePage(at: Instant): PhonePage {
        val screen = screenOnNow()
        val readUntil = phoneReadUntil()
        val trend = phoneTrend(events, phoneTrendDays, at, zone(), screen, readUntil)
        val since = trend.bars.first().key.let { LocalDate.parse(it).atStartOfDay(zone()).toInstant().toEpochMilli() }
        return PhonePage(
            accessGranted = phoneAccess(),
            readUntil = readUntil,
            today = phoneToday(events, at, zone(), screen, readUntil),
            trend = trend,
            firstApps = firstApps(phoneRows(at), since),
            nudges = unlockNudgeTotals(events, since),
        )
    }

    private fun phoneRows(at: Instant = now()) = unlockRows(
        events,
        at.toEpochMilli(),
        screenOnNow(),
        phoneReadUntil()?.toEpochMilli(),
    )

    fun openPhoneBar(bar: Bar) {
        val rows = phoneRows().inBar(bar, zone())
        Diag.log("stats", "drill into phone use \"${bar.key}\": ${rows.size} unlock(s)")
        _detail.value = Detail(bar.label, emptyList(), rows.sortedByDescending { it.at })
    }

    fun openPhoneApp(entry: TopEntry) {
        val first = _page.value?.phone?.trend?.bars?.first()?.key ?: return
        val since = LocalDate.parse(first).atStartOfDay(zone()).toInstant().toEpochMilli()
        val rows = phoneRows().forApp(entry.key, since)
        Diag.log("stats", "drill into phone use app \"${entry.key}\": ${rows.size} unlock(s)")
        _detail.value = Detail(appLabel(entry.key), emptyList(), rows.sortedByDescending { it.at })
    }

    fun openBar(bar: Bar) = open(bar.label, current().inBar(bar, zone()))

    fun openTop(kind: TopKind, entry: TopEntry) = open(entry.label, current().forTop(kind, entry.key))

    fun closeDetail() {
        _detail.value = null
    }

    private fun current(): List<StatEvent.Listen> {
        val period = _page.value?.period ?: Period.WEEK
        return events.filterIsInstance<StatEvent.Listen>().within(period, now(), zone())
    }

    private fun open(title: String, listens: List<StatEvent.Listen>) {
        Diag.log("stats", "drill into \"$title\": ${listens.size} listen(s)")
        _detail.value = Detail(title, listens.sortedByDescending { it.at })
    }

    companion object {
        private const val DEFAULT_TREND_DAYS = 7
        private const val PLAY_QUALITY_DAYS = 7

        fun factory(container: AppContainer, appLabel: (String) -> String): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    StatsViewModel(
                        load = {
                            container.phoneUse.sync("stats opened")
                            container.statsLog.all("the stats page")
                        },
                        breaks = { container.exsurge.breaks.map(BreakOutcome::record) },
                        exsurgeOn = { container.exsurge.view.value.settings.enabled },
                        phoneAccess = container.phoneUse::accessGranted,
                        screenOnNow = container.phoneUse::screenOn,
                        phoneReadUntil = container.phoneUse::stoppedReadingAt,
                        appLabel = appLabel,
                    )
                }
            }
    }
}

internal fun List<StatEvent>.withEachPlayOnce(): List<StatEvent> {
    val plays = HashSet<String>()
    return filter { it !is StatEvent.Listen || plays.add(it.playId) }
}

private fun BreakOutcome.record() = BreakRecord(
    at = resolvedAt.toEpochMilli(),
    kind = when (kind) {
        OutcomeKind.COMPLETED -> BreakKind.COMPLETED
        OutcomeKind.SKIPPED -> BreakKind.SKIPPED
        OutcomeKind.MISSED -> BreakKind.MISSED
    },
    credited = credited,
    snoozes = snoozes,
    steps = steps,
    standingMs = breakStartedAt?.let { Duration.between(it, resolvedAt).toMillis() } ?: 0,
    practised = practised,
)
