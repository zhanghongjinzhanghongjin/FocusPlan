package app.focusplan.domain

import java.time.*

data class AvailableInterval(val start: Instant, val end: Instant) {
    fun millisBefore(limit: Instant): Long = if (limit <= start) 0 else Duration.between(start, minOf(limit, end)).toMillis()
}

/** Intersect wall-clock minutes with each constant-offset part of the actual local day. */
private fun windows(date: LocalDate, zone: ZoneId, start: Int, end: Int, now: Instant): List<AvailableInterval> {
    val midnight = date.atStartOfDay()
    var cursor = date.atStartOfDay(zone).toInstant()
    val finish = date.plusDays(1).atStartOfDay(zone).toInstant()
    return buildList {
        while (cursor < finish) {
            val boundary = minOf(zone.rules.nextTransition(cursor)?.instant ?: finish, finish)
            val offset = zone.rules.getOffset(cursor)
            val first = maxOf(cursor, now, midnight.plusMinutes(start.toLong()).toInstant(offset))
            val last = minOf(boundary, midnight.plusMinutes(end.toLong()).toInstant(offset))
            if (first < last) add(AvailableInterval(first, last))
            cursor = boundary
        }
    }
}

fun studyCapacity(hours: StudyHours, classes: List<ClassOccurrence>, now: ZonedDateTime, days: Int): Map<Long, List<AvailableInterval>> {
    val byDay = classes.groupBy { it.day }
    return (0 until days).associate { index ->
        val date = now.toLocalDate().plusDays(index.toLong())
        val day = date.toEpochDay()
        val occupied = byDay[day].orEmpty().sortedBy { it.startMinute }
        val free = buildList {
            for (slot in hours.slots.filter { it.weekday == date.dayOfWeek.value }.sortedBy { it.start }) {
                var start = slot.start
                for (lesson in occupied) {
                    if (lesson.endMinute <= start) continue
                    if (lesson.startMinute >= slot.end) break
                    if (start < lesson.startMinute) addAll(windows(date, now.zone, start, lesson.startMinute, now.toInstant()))
                    start = maxOf(start, lesson.endMinute)
                    if (start >= slot.end) break
                }
                if (start < slot.end) addAll(windows(date, now.zone, start, slot.end, now.toInstant()))
            }
        }
        day to free
    }
}
