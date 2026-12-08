package app.focusplan.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningCalendarTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private fun day(value: String) = LocalDate.parse(value).toEpochDay()
    private fun time(value: String) = Instant.parse(value).toEpochMilli()

    @Test fun mondayFirstGridIncludesLeapDayAndCompletesLastWeek() {
        val cells = monthCells(day("2024-02-15"))
        assertEquals(listOf(day("2024-01-29"), day("2024-01-30"), day("2024-01-31"), day("2024-02-01")), cells.take(4))
        assertEquals(day("2024-02-29"), cells[31])
        assertEquals(29, cells.count { LocalDate.ofEpochDay(it).monthValue == 2 })
        assertEquals(day("2024-03-10"), cells.last())
        assertEquals(42, cells.size)
        assertEquals(42, monthCells(day("2026-03-01")).size)
    }

    @Test fun monthSelectionCrossesYearAndClampsShortMonths() {
        assertEquals(day("2026-01-31"), shiftMonth(day("2025-12-31"), 1))
        assertEquals(day("2024-02-29"), shiftMonth(day("2024-03-31"), -1))
    }

    @Test fun selectedDayIncludesRealCompletionsDeadlinesEventsAndSessionsInTimeOrder() {
        val selected = day("2026-01-01")
        val due = time("2026-01-01T01:00:00Z")
        val done = time("2025-12-31T17:00:00Z")
        val planned = PlanTask(3, plannedDay = selected, dueAt = due)
        val previous = PlanTask(4, plannedDay = selected - 1, completedAt = done)
        val session = CalendarActivity(selected, due + 3000, ActivityKind.FOCUS, 1)
        val calendar = LearningCalendar(planned.activities(zone) + previous.activities(zone) + listOf(
            session, eventActivity(5, "EXAM", selected, 720, zone),
            eventActivity(6, "CONTEST", selected, null, zone)
        ))
        assertEquals(CalendarMark.entries.toSet(), calendar.marks(selected).toSet())
        assertEquals(listOf(ActivityKind.PLAN, ActivityKind.EVENT, ActivityKind.COMPLETION,
            ActivityKind.DUE, ActivityKind.FOCUS, ActivityKind.EXAM_OR_DDL), calendar.activities(selected).map { it.kind })
        assertEquals(listOf(ActivityKind.PLAN), calendar.activities(selected - 1).map { it.kind })
        assertTrue(calendar.activities(selected + 1).isEmpty())
    }

    @Test fun selectedDateLimitsMonthlyWeeklyAndDailyActualDurations() {
        val selected = day("2026-01-02")
        val stats = summarizeStudy(selected, listOf(
            StudySample(selected - 2, 1000, true), StudySample(selected - 1, 3000, true),
            StudySample(selected, 4000, false), StudySample(selected, 5000, true),
            StudySample(selected + 1, 6000, true)
        ), listOf(selected - 1, selected, selected + 1))
        assertEquals(9000, stats.todayFocusMs)
        assertEquals(12000, stats.monthFocusMs)
        assertEquals(13000, stats.weekFocusMs)
        assertEquals(1, stats.todayTasks)
        assertEquals(1, stats.todayRounds)
        assertEquals(9000, stats.daily.last().focusMs)
        assertEquals(13000, stats.weekly.last().focusMs)
    }

    @Test fun preciseClockUsesDeviceTimeAcrossYearsAndOnResume() {
        val target = day("2026-01-01")
        val midnight = time("2025-12-31T16:00:00Z")
        assertEquals(EventRemaining.Ticking(2), eventRemaining(target, 0, midnight - 1500, zone))
        assertEquals(EventRemaining.Ticking(1), eventRemaining(target, 0, midnight - 500, zone))
        assertEquals(EventRemaining.Due, eventRemaining(target, 0, midnight, zone))
        assertEquals(EventRemaining.Expired, eventRemaining(target, 0, midnight + 180_000, zone))
    }

    @Test fun allDayEventsRemainDatesIncludingTodayTomorrowAndYesterday() {
        val now = time("2024-02-28T17:30:00Z")
        assertEquals(EventRemaining.AllDay(0), eventRemaining(day("2024-02-29"), null, now, zone))
        assertEquals(EventRemaining.AllDay(1), eventRemaining(day("2024-03-01"), null, now, zone))
        assertEquals(EventRemaining.AllDay(-1), eventRemaining(day("2024-02-28"), null, now, zone))
    }

    @Test fun preciseClockCountsActualSecondsAcrossDaylightSavingTransition() {
        val zone = ZoneId.of("America/New_York")
        val midnight = time("2024-03-10T05:00:00Z")
        assertEquals(EventRemaining.Ticking(23 * 3600L), eventRemaining(day("2024-03-11"), 0, midnight, zone))
        assertEquals(EventRemaining.AllDay(1), eventRemaining(day("2024-03-11"), null, midnight, zone))
    }
}
