package app.focusplan.domain

import java.time.ZoneId
import kotlin.math.abs

data class TaskMoveSuggestion(val task: WorkItem, val target: Long, val days: Int, val originExcess: Long, val targetFree: Long)

/** Preview a single manual move. Exam chapters retain their own scheduling rules. */
fun Workload.suggestMove(zone: ZoneId): TaskMoveSuggestion? {
    for (task in planned.sortedWith(compareBy({ it.highPriority }, { it.id }))) {
        val origin = task.plan ?: continue
        val excess = dailyExcess[origin] ?: continue
        if (task.examPlanId != null || task.minutes == 0L) continue
        val deadlineDay = task.due?.atZone(zone)?.toLocalDate()?.toEpochDay()
        val target = daily.filter { row ->
            row.day != origin && (row.balance ?: 0) >= task.minutes && (deadlineDay == null || row.day < deadlineDay)
        }.minByOrNull { abs(it.day - origin) } ?: continue
        return TaskMoveSuggestion(task,target.day,days,excess,requireNotNull(target.balance))
    }
    return null
}
