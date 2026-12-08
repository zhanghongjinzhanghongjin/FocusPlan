package app.focusplan.domain

import java.time.*

data class WorkItem(
    val id: Long, val title: String, val plan: Long?, val due: Instant?, val estimate: Int?,
    val highPriority: Boolean = false, val examPlanId: Long? = null, val closed: Boolean = false
) {
    val minutes get() = estimate?.takeIf { it in 1..1440 }?.toLong() ?: 0L
}

enum class LoadLevel(val label: String) {
    UNSET("尚未设置"), ZERO("无可用容量"), LOW("低风险"), MEDIUM("中风险"), HIGH("高风险")
}
data class DailyLoad(val day: Long, val capacity: Long?, val assigned: Long, val count: Int,
    val pendingDue: Long, val pendingCount: Int) {
    val balance get() = capacity?.minus(assigned)
}

data class Workload(
    val days: Int, val level: LoadLevel, val planned: List<WorkItem>, val pending: List<WorkItem>,
    val overdue: List<WorkItem>, val backlog: List<WorkItem>, val pastPlans: List<WorkItem>,
    val upcoming: List<WorkItem>, val conflicts: List<WorkItem>, val unknown: List<WorkItem>,
    val needed: Long, val capacity: Long, val ratio: Double?, val dailyExcess: Map<Long,Long>,
    val deadlineShortfalls: Map<Instant,Long>, val daily: List<DailyLoad>
)

fun analyzeWorkload(tasks: List<WorkItem>, capacity: Map<Long,List<AvailableInterval>>?, now: ZonedDateTime, days: Int): Workload {
    val today = now.toLocalDate().toEpochDay()
    val window = today until today + days
    val end = now.toLocalDate().plusDays(days.toLong()).atStartOfDay(now.zone).toInstant()
    val active = tasks.asSequence().filterNot { it.closed }.distinctBy { it.id }.toList()
    val late = active.filter { it.due != null && it.due < now.toInstant() }
    val live = active - late.toSet()
    val deadlines = live.filter { it.due != null && it.due < end }.sortedBy { it.due }
    val upcomingIds = deadlines.mapTo(hashSetOf()) { it.id }
    val planned = live.filter { it.plan != null && (it.plan in window || it.id in upcomingIds && it.plan >= today) }
    val pending = deadlines.filter { it.plan == null }
    val past = live.filter { it.plan != null && it.plan < today }
    val backlog = live.filter { it.plan == null && it.due == null }
    val demand = planned + pending + past + late
    val needed = demand.sumOf { it.minutes }
    val slots = capacity.orEmpty().filterKeys { it in window }
    fun available(intervals: List<AvailableInterval>, until: Instant) = intervals.sumOf { it.millisBefore(until) } / 60_000
    val all = slots.values.flatten()
    val total = available(all, end)
    val ratio = if (total > 0) needed.toDouble() / total else null
    val daily = planned.filter { it.plan in window }.groupBy { requireNotNull(it.plan) }
    val pendingByDeadline = pending.groupBy { requireNotNull(it.due).atZone(now.zone).toLocalDate().toEpochDay() }
    val dailyRows = window.map { day ->
        val assigned = daily[day].orEmpty()
        val awaiting = pendingByDeadline[day].orEmpty()
        DailyLoad(day, capacity?.let { available(slots[day].orEmpty(), end) }, assigned.sumOf { it.minutes },
            assigned.size, awaiting.sumOf { it.minutes }, awaiting.size)
    }
    val excess = if (capacity == null) emptyMap() else daily.mapValues { (day, items) ->
        items.sumOf { it.minutes } - available(slots[day].orEmpty(),end)
    }.filterValues { it > 0 }
    // By each deadline, earlier planned days also consume capacity. Each task counts at most once.
    val deficits = mutableMapOf<Instant,Long>()
    if (capacity != null) for (due in deadlines.mapNotNull { it.due }.distinct()) {
        val day = due.atZone(now.zone).toLocalDate().toEpochDay()
        val committed = (planned + pending + past).filter {
            it.due != null && it.due <= due || it.plan in today until day
        }.sumOf { it.minutes }
        val sameDay = daily[day].orEmpty().filter { it.due != null && it.due <= due }.sumOf { it.minutes }
        val deficit = maxOf(committed - available(all,due), sameDay - available(slots[day].orEmpty(),due))
        if (deficit > 0) deficits[due] = deficit
    }
    val level = when {
        capacity == null -> LoadLevel.UNSET
        total == 0L -> LoadLevel.ZERO
        needed > total || excess.isNotEmpty() || deficits.isNotEmpty() -> LoadLevel.HIGH
        needed * 10 > total * 7 -> LoadLevel.MEDIUM
        else -> LoadLevel.LOW
    }
    val conflicts = demand.filter { it.plan != null && it.due != null && it.plan > it.due.atZone(now.zone).toLocalDate().toEpochDay() }
    return Workload(days,level,planned,pending,late,backlog,past,deadlines,conflicts,(demand + backlog).filter { it.minutes == 0L },
        needed,total,ratio,excess,deficits,dailyRows)
}
