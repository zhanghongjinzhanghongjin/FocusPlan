package app.focusplan.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

const val UNASSIGNED_COURSE_FILTER = 0L

fun matchesTaskCourse(courseId: Long?, filterId: Long?): Boolean = when (filterId) {
    null -> true
    UNASSIGNED_COURSE_FILTER -> courseId == null
    else -> courseId == filterId
}

enum class Priority { HIGH, MEDIUM, LOW }
enum class TaskStatus { ALL, OPEN, DONE }
enum class TaskSort { DEADLINE, PRIORITY, CREATED, ESTIMATE }

data class PlanTask(
    val id: Long,
    val tagId: Long? = null,
    val priority: Priority = Priority.MEDIUM,
    val plannedDay: Long,
    val dueAt: Long? = null,
    val createdAt: Long = 0,
    val estimateMinutes: Int = 25,
    val completedAt: Long? = null
)

data class TaskFilter(
    val day: Long? = null,
    val tagId: Long? = null,
    val status: TaskStatus = TaskStatus.ALL,
    val priority: Priority? = null,
    val sort: TaskSort = TaskSort.DEADLINE
)

fun filterTasks(tasks: List<PlanTask>, filter: TaskFilter): List<PlanTask> {
    val comparator = when (filter.sort) {
        TaskSort.DEADLINE -> compareBy<PlanTask> { it.dueAt == null }.thenBy { it.dueAt }
        TaskSort.PRIORITY -> compareBy { it.priority }
        TaskSort.CREATED -> compareByDescending { it.createdAt }
        TaskSort.ESTIMATE -> compareBy { it.estimateMinutes }
    }
    return tasks.filter {
        (filter.day == null || it.plannedDay == filter.day) &&
            (filter.tagId == null || it.tagId == filter.tagId) &&
            (filter.priority == null || it.priority == filter.priority) &&
            when (filter.status) {
                TaskStatus.ALL -> true
                TaskStatus.OPEN -> it.completedAt == null
                TaskStatus.DONE -> it.completedAt != null
            }
    }.sortedWith(comparator.thenByDescending { it.createdAt }.thenByDescending { it.id })
}

fun weekDays(day: Long): List<Long> {
    val monday = LocalDate.ofEpochDay(day).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
    return List(7) { monday + it }
}

fun daysUntil(today: Long, target: Long): Long = target - today

fun <T> compareEvents(pinned: (T) -> Boolean, day: (T) -> Long, id: (T) -> Long): Comparator<T> =
    compareByDescending(pinned).thenBy(day).thenBy(id)
