package app.focusplan.domain

import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class TaskMoveSuggestionTest {
    @Test fun proposesOnlyOrdinaryTasksWithinSlackAndBeforeDeadline() {
        val now = ZonedDateTime.parse("2026-12-02T10:00:00+08:00")
        val d = now.toLocalDate().toEpochDay()
        val free = mapOf(d+1 to listOf(AvailableInterval(now.plusDays(1).toInstant(),now.plusDays(1).plusHours(2).toInstant())))
        val task = WorkItem(1,"4",d,null,120)
        fun move(item: WorkItem) = analyzeWorkload(listOf(item),free,now,7).suggestMove(now.zone)
        assertEquals(d+1,move(task)?.target)
        assertEquals(d,task.plan)
        assertNull(move(task.copy(estimate=121)))
        assertNull(move(task.copy(examPlanId=2)))
        assertNull(move(task.copy(due=now.plusDays(1).toInstant())))
        assertNull(move(task.copy(closed=true)))
    }
}
