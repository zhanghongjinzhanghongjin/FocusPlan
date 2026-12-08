package app.focusplan.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class StudySummaryTest {
    @Test fun countsOnlyFullSessionsAndIncludesPartialDurations() {
        val today = LocalDate.of(2026, 4, 8).toEpochDay()
        val stats = summarizeStudy(today, listOf(
            StudySample(today, 1_500_000, true),
            StudySample(today, 180_000, false),
            StudySample(today - 2, 900_000, true),
            StudySample(today - 3, 600_000, true),
            StudySample(today + 1, 500_000, true)
        ), listOf(today, today, today - 2, today - 3, today + 1))
        assertEquals(1_680_000L, stats.todayFocusMs)
        assertEquals(2_580_000L, stats.weekFocusMs)
        assertEquals(1, stats.todayRounds)
        assertEquals(2, stats.todayTasks)
        assertEquals(3, stats.weekTasks)
        assertEquals(7, stats.daily.size)
        assertEquals(4, stats.weekly.size)
        assertEquals(2_580_000L, stats.weekly.last().focusMs)
    }
}
