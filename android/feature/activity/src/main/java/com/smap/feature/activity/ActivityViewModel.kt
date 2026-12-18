package com.smap.feature.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.database.dao.TripDao
import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.trip.TripStatsAggregator
import com.smap.core.domain.trip.TripSummaryRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class Period(val label: Int) {
    TODAY(R.string.today),
    WEEK(R.string.week),
    MONTH(R.string.month),
    YEAR(R.string.year),
    ALL(R.string.all_time);

    fun start(today: LocalDate): LocalDate = when (this) {
        TODAY -> today
        WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        MONTH -> today.withDayOfMonth(1)
        YEAR -> today.withDayOfYear(1)
        ALL -> LocalDate.MIN
    }
}

internal fun TripEntity.day(zone: ZoneId): LocalDate = Instant.ofEpochMilli(startTimeMs).atZone(zone).toLocalDate()

internal class ActivityState(val period: Period, val trips: List<TripEntity>, zone: ZoneId) {
    val stats = TripStatsAggregator.aggregate(
        trips.map {
            TripSummaryRecord(it.day(zone).toString(), it.distanceMeters, it.durationSeconds, it.maxSpeedKmh)
        }
    )
}

@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val dao: TripDao,
    private val runner: com.smap.core.location.LiveNavigationRunner
) : ViewModel() {
    internal val completed = runner.lastCompletedTripId

    internal fun trip(id: String) = dao.observeById(id)

    internal fun acknowledge(id: String) {
        if (completed.value == id) runner.clearLastCompletedTripId()
    }

    private val period = MutableStateFlow(Period.ALL)
    internal val state = combine(period, dao.observeAll()) { selected, trips ->
        val zone = ZoneId.systemDefault()
        val start = selected.start(LocalDate.now(zone))
        ActivityState(selected, trips.filter { it.day(zone) >= start }, zone)
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    fun select(value: Period) {
        period.value = value
    }
}
