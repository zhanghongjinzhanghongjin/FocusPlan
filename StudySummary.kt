package app.focusplan.domain

data class StudySample(val day: Long, val durationMs: Long, val completed: Boolean)
data class StudyPeriod(val startDay: Long, val focusMs: Long, val tasks: Int)
data class StudySummary(
    val todayFocusMs: Long,
    val weekFocusMs: Long,
    val monthFocusMs: Long,
    val todayRounds: Int,
    val todayTasks: Int,
    val weekTasks: Int,
    val daily: List<StudyPeriod>,
    val weekly: List<StudyPeriod>
)

fun summarizeStudy(today: Long, sessions: List<StudySample>, completedDays: List<Long>): StudySummary {
    val studyByDay = sessions.filter { it.day <= today }.groupBy { it.day }
    val tasksByDay = completedDays.filter { it <= today }.groupingBy { it }.eachCount()
    fun period(start: Long, days: Int): StudyPeriod {
        val dates = start until start + days
        return StudyPeriod(
            start,
            dates.sumOf { day -> studyByDay[day]?.sumOf { it.durationMs } ?: 0 },
            dates.sumOf { day -> tasksByDay[day] ?: 0 }
        )
    }
    val daily = List(7) { period(today - 6 + it, 1) }
    val monthStart = java.time.LocalDate.ofEpochDay(today).withDayOfMonth(1).toEpochDay()
    val monday = weekDays(today).first()
    val weekly = List(4) { period(monday - 7L * (3 - it), 7) }
    return StudySummary(
        todayFocusMs = daily.last().focusMs,
        weekFocusMs = weekly.last().focusMs,
        monthFocusMs = period(monthStart, (today - monthStart + 1).toInt()).focusMs,
        todayRounds = studyByDay[today]?.count { it.completed } ?: 0,
        todayTasks = daily.last().tasks,
        weekTasks = weekly.last().tasks,
        daily = daily,
        weekly = weekly
    )
}
