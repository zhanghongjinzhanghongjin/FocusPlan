package app.focusplan.domain

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class WorkloadTest {
    private val now = ZonedDateTime.parse("2026-12-02T08:00:00+08:00")
    private val d = now.toLocalDate().toEpochDay()
    private val slots = mapOf(d to listOf(AvailableInterval(now.toInstant(),now.plusMinutes(100).toInstant())))
    private fun task(id: Long, n: Int?, day: Long? = d, due: Instant? = null) = WorkItem(id,"Task $id",day,due,n)
    @Test fun thresholdsAndMissingCapacity() {
        for ((minutes, level) in listOf(70 to LoadLevel.LOW, 71 to LoadLevel.MEDIUM,100 to LoadLevel.MEDIUM,101 to LoadLevel.HIGH)) {
            assertEquals(level,analyzeWorkload(listOf(task(1,minutes)),slots,now,7).level)
        }
        assertEquals(LoadLevel.UNSET,analyzeWorkload(emptyList(),null,now,7).level)
        assertEquals(LoadLevel.ZERO,analyzeWorkload(emptyList(),emptyMap(),now,7).level)
        assertEquals(0.0,analyzeWorkload(emptyList(),slots,now,7).ratio!!,0.0)
    }
    @Test fun classificationsDeadlinesAndNoDoubleCounting() {
        val chapter = task(1,10).copy(examPlanId=2)
        val tasks = listOf(chapter,chapter,task(2,30,null,now.plusMinutes(20).toInstant()),task(3,null,null),
            task(4,5,d+1,now.minusSeconds(1).toInstant()),task(5,60).copy(closed=true),
            task(6,0,d-1),task(7,5,d+8,now.toInstant()))
        val result = analyzeWorkload(tasks,slots,now,7)
        assertEquals(50L,result.needed)
        assertEquals(listOf(2L),result.pending.map { it.id })
        assertEquals(4L,result.overdue.single().id)
        assertEquals(3L,result.backlog.single().id)
        assertEquals(6L,result.pastPlans.single().id)
        assertEquals(2,result.unknown.size)
        assertEquals(setOf(4L,7L),result.conflicts.map { it.id }.toSet())
        assertEquals(LoadLevel.HIGH,result.level)
        assertEquals(5L,result.deadlineShortfalls[now.toInstant()])
    }
    @Test fun exclusiveWindowAndDailyCapacity() {
        val tasks = listOf(6L,7L,29L,30L).map { task(it,10,d+it) } +
            task(80,20,null,now.toLocalDate().plusDays(7).atStartOfDay(now.zone).toInstant())
        val week = analyzeWorkload(tasks,slots,now,7)
        assertEquals(10L,week.needed)
        assertEquals(mapOf(d+6 to 10L),week.dailyExcess)
        assertEquals(50L,analyzeWorkload(tasks,slots,now,30).needed)
    }
}
