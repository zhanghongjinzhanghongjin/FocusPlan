package app.focusplan.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** Six complete Monday-first weeks, including selectable days from the adjacent months. */
fun monthCells(selectedDay: Long): List<Long> {
    val first = YearMonth.from(LocalDate.ofEpochDay(selectedDay)).atDay(1)
    val monday = first.toEpochDay() - (first.dayOfWeek.value - 1)
    return List(42) { monday + it }
}

fun shiftMonth(day: Long, months: Long): Long = LocalDate.ofEpochDay(day).plusMonths(months).toEpochDay()

enum class CalendarMark { PLAN, COMPLETION, DEADLINE, EVENT, FOCUS }
enum class ActivityKind(val mark: CalendarMark) {
    PLAN(CalendarMark.PLAN), DUE(CalendarMark.DEADLINE), COMPLETION(CalendarMark.COMPLETION),
    EXAM_OR_DDL(CalendarMark.DEADLINE), EVENT(CalendarMark.EVENT), FOCUS(CalendarMark.FOCUS)
}

data class CalendarActivity(val day: Long, val timeMs: Long?, val kind: ActivityKind, val sourceId: Long)

class LearningCalendar(activities: List<CalendarActivity>) {
    private val byDay = activities.groupBy { it.day }
    fun activities(day: Long) = byDay[day].orEmpty().sortedWith(
        compareBy<CalendarActivity> { it.timeMs }.thenBy { it.kind }.thenBy { it.sourceId }
    )
    fun marks(day: Long) = byDay[day].orEmpty().map { it.kind.mark }.distinct().sorted()
}

fun PlanTask.activities(zone: ZoneId): List<CalendarActivity> = buildList {
    fun dayOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()
    add(CalendarActivity(plannedDay, null, ActivityKind.PLAN, id))
    dueAt?.let { add(CalendarActivity(dayOf(it), it, ActivityKind.DUE, id)) }
    completedAt?.let { add(CalendarActivity(dayOf(it), it, ActivityKind.COMPLETION, id)) }
}

fun eventActivity(id: Long, type: String, day: Long, minute: Int?, zone: ZoneId): CalendarActivity {
    val kind = when (type) {
        "EXAM", "DEADLINE", "HOMEWORK" -> ActivityKind.EXAM_OR_DDL
        else -> ActivityKind.EVENT
    }
    return CalendarActivity(day, minute?.let { eventTargetMs(day, it, zone) }, kind, id)
}

fun eventTargetMs(day: Long, minute: Int, zone: ZoneId): Long =
    LocalDate.ofEpochDay(day).atTime(LocalTime.of(minute / 60, minute % 60)).atZone(zone).toInstant().toEpochMilli()

sealed interface EventRemaining {
    data class AllDay(val days: Long) : EventRemaining
    data class Ticking(val seconds: Long) : EventRemaining
    data object Due : EventRemaining
    data object Expired : EventRemaining
}

fun eventRemaining(day: Long, minute: Int?, now: Long, zone: ZoneId): EventRemaining {
    if (minute == null) {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
        return EventRemaining.AllDay(day - today)
    }
    val delta = eventTargetMs(day, minute, zone) - now
    return when {
        delta > 0 -> EventRemaining.Ticking((delta - 1) / 1000 + 1)
        delta > -1000 -> EventRemaining.Due
        else -> EventRemaining.Expired
    }
}
