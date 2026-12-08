package app.focusplan.domain

import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class DailyLoadTest {
    @Test fun deadlineOnlyDemandIsVisibleWithoutBookingTime() {
        val now = ZonedDateTime.parse("2026-12-02T12:00:00+08:00")
        val day = now.toLocalDate().toEpochDay()
        val item = WorkItem(3,"4",day,null,90)
        val pending = WorkItem(4,"控制器",null,now.plusHours(3).toInstant(),40)
        val slots = mapOf(day to listOf(AvailableInterval(now.toInstant(),now.plusHours(1).toInstant())))
        val result = analyzeWorkload(listOf(item,item,pending),slots,now,30)
        assertEquals(30,result.daily.size)
        assertEquals(DailyLoad(day,60,90,1,40,1),result.daily.first())
        assertEquals(-30L,result.daily.first().balance)
        assertEquals(130L,result.needed)
        assertNull(analyzeWorkload(listOf(item),null,now,7).daily.first().capacity)
    }
}
