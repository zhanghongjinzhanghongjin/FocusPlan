package app.focusplan.domain

import java.time.LocalDate

enum class StudyWindow { DAY, WEEK, MONTH }

data class StudyRange(val firstDay: Long, val endExclusive: Long) {
    operator fun contains(day: Long) = day >= firstDay && day < endExclusive
}

data class FocusBucket(val day: Long, val courseId: Long?, val durationMs: Long, val completedCount: Int)
data class PlannedBucket(val day: Long, val courseId: Long?, val planned: Int, val completed: Int)
data class StudyTotals(val focusMs: Long, val focusCount: Int, val planned: Int, val plannedDone: Int, val actualDone: Int)
data class CourseStudy(
    val courseId: Long?, val focusMs: Long, val planned: Int, val plannedDone: Int,
    val share: Double?
)
data class StudyAnalytics(
    val totals: Map<StudyWindow, StudyTotals>,
    val courses: Map<StudyWindow, List<CourseStudy>>,
    val daily: List<StudyPeriod>,
    val weekly: List<StudyPeriod>
)

fun studyRanges(today: Long): Map<StudyWindow, StudyRange> = mapOf(
    StudyWindow.DAY to StudyRange(today, today + 1),
    StudyWindow.WEEK to StudyRange(weekDays(today).first(), today + 1),
    StudyWindow.MONTH to StudyRange(LocalDate.ofEpochDay(today).withDayOfMonth(1).toEpochDay(), today + 1)
)

fun firstAnalyticsDay(today: Long): Long =
    minOf(studyRanges(today).getValue(StudyWindow.MONTH).firstDay, weekDays(today).first() - 21, today - 6)

fun analyzeStudy(today: Long, focus: List<FocusBucket>, plans: List<PlannedBucket>, actualDays: List<Long>): StudyAnalytics {
    val ranges = studyRanges(today)
    val actualCounts = actualDays.filter { it <= today }.groupingBy { it }.eachCount()
    val dailyFocus = focus.filter { it.day <= today }.groupingBy { it.day }.fold(0L) { total, bucket -> total + bucket.durationMs }
    fun period(start: Long, days: Int) = StudyPeriod(start,
        (start until start + days).sumOf { dailyFocus[it] ?: 0L },
        (start until start + days).sumOf { actualCounts[it] ?: 0 })

    val totals = mutableMapOf<StudyWindow, StudyTotals>()
    val courses = mutableMapOf<StudyWindow, List<CourseStudy>>()
    for ((window, range) in ranges) {
        val focused = focus.filter { it.day in range }
        val planned = plans.filter { it.day in range }
        val focusMs = focused.sumOf { it.durationMs }
        totals[window] = StudyTotals(focusMs, focused.sumOf { it.completedCount },
            planned.sumOf { it.planned }, planned.sumOf { it.completed },
            actualCounts.entries.filter { it.key in range }.sumOf { it.value })
        val focusByCourse = focused.groupingBy { it.courseId }.fold(0L) { total, bucket -> total + bucket.durationMs }
        val plansByCourse = planned.groupBy { it.courseId }
        courses[window] = (focusByCourse.keys + plansByCourse.keys).map { courseId ->
            val duration = focusByCourse[courseId] ?: 0
            val tasks = plansByCourse[courseId].orEmpty()
            CourseStudy(courseId, duration, tasks.sumOf { it.planned }, tasks.sumOf { it.completed },
                if (focusMs == 0L) null else duration.toDouble() / focusMs)
        }.sortedWith(compareByDescending<CourseStudy> { it.focusMs }.thenByDescending { it.planned }.thenBy { it.courseId })
    }
    val monday = ranges.getValue(StudyWindow.WEEK).firstDay
    return StudyAnalytics(totals, courses, List(7) { period(today - 6 + it, 1) },
        List(4) { period(monday - 7L * (3 - it), 7) })
}
