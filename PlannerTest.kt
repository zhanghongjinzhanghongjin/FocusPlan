package app.focusplan.domain

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PlannerTest {
    private fun day(iso: String) = LocalDate.parse(iso).toEpochDay()

    @Test fun unassignedCourseFilterIsDistinctFromAllAndSpecificCourse() {
        val rows = listOf(1L to null, 2L to 8L, 3L to 9L)
        assertEquals(listOf(1L, 2L, 3L), rows.filter { matchesTaskCourse(it.second, null) }.map { it.first })
        assertEquals(listOf(1L), rows.filter { matchesTaskCourse(it.second, UNASSIGNED_COURSE_FILTER) }.map { it.first })
        assertEquals(listOf(2L), rows.filter { matchesTaskCourse(it.second, 8L) }.map { it.first })
    }

    @Test fun countdownHandlesMonthYearLeapDayAndPast() {
        assertEquals(1L, daysUntil(day("2024-02-28"), day("2024-02-29")))
        assertEquals(2L, daysUntil(day("2024-02-28"), day("2024-03-01")))
        assertEquals(1L, daysUntil(day("2025-12-31"), day("2026-01-01")))
        assertEquals(0L, daysUntil(day("2026-04-04"), day("2026-04-04")))
        assertEquals(-3L, daysUntil(day("2026-04-04"), day("2026-04-01")))
    }

    @Test fun weekStartsMondayEvenAcrossYear() {
        val week = weekDays(day("2026-01-04"))
        assertEquals((day("2025-12-29")..day("2026-01-04")).toList(), week)
    }

    @Test fun filtersCombineAndSortByPriorityAndDeadline() {
        val initial = listOf(
            PlanTask(1, tagId = 4, priority = Priority.LOW, plannedDay = 5),
            PlanTask(2, tagId = 4, priority = Priority.HIGH, plannedDay = 5, dueAt = 99),
            PlanTask(3, tagId = 9, priority = Priority.HIGH, plannedDay = 5),
            PlanTask(4, tagId = 4, priority = Priority.HIGH, plannedDay = 5, completedAt = 4),
            PlanTask(5, tagId = 4, priority = Priority.HIGH, plannedDay = 6)
        )
        val criteria = TaskFilter(tagId = 4, status = TaskStatus.OPEN, day = 5)
        assertEquals(listOf(2L, 1L), filterTasks(initial, criteria.copy(sort = TaskSort.PRIORITY)).map { it.id })
        assertEquals(listOf(2L, 1L), filterTasks(initial, criteria).map { it.id })
        assertEquals(listOf(4L), filterTasks(initial, criteria.copy(status = TaskStatus.DONE)).map { it.id })
    }

    @Test fun pinnedEventsComeFirstThenTargetDate() {
        val events = listOf(Triple(1L, false, 2L), Triple(2L, true, 9L), Triple(3L, false, 1L))
        assertEquals(listOf(2L, 3L, 1L), events.sortedWith(compareEvents({ it.second }, { it.third }, { it.first })).map { it.first })
    }
}
