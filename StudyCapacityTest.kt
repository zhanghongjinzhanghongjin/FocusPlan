package app.focusplan.domain

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class StudyCapacityTest {
    @Test fun effectiveLessonsAreDeductedOnlyOnceAfterMovesAndCancellations() {
        val now = ZonedDateTime.parse("2026-11-30T09:15:00+08:00")
        val d = now.toLocalDate().toEpochDay()
        val term = TeachingTerm(1,d,d+20)
        val rule = ClassRule(1,1,1,1,540,600,"",1,3,TeachingRepeat.ODD)
        val second = rule.copy(id=2,repeat=TeachingRepeat.EVEN)
        val changes = listOf(ClassException(1,d,ExceptionKind.CANCEL),
            ClassException(2,d+7,ExceptionKind.MOVE,d+8,540,570,null),
            ClassException(1,d+14,ExceptionKind.MOVE,d+14,570,630,null))
        val effective = expandClasses(listOf(term),listOf(rule,second),changes,d,d+29)
        val hours = StudyHours((1..7).map { StudySlot(it,540,660) })
        val capacity = studyCapacity(hours,effective + effective,now,30)
        fun minutes(day: Long) = capacity.getValue(day).sumOf { it.millisBefore(it.end) } / 60000
        assertEquals(105L,minutes(d)); assertEquals(120L,minutes(d+7))
        assertEquals(90L,minutes(d+8)); assertEquals(60L,minutes(d+14)); assertEquals(120L,minutes(d+21))
    }
    @Test fun daylightSavingRepeatedHourAndMissingHour() {
        val hours = StudyHours(listOf(StudySlot(7,60,180)))
        fun total(date: String) = studyCapacity(hours,emptyList(),LocalDate.parse(date).atStartOfDay(ZoneId.of("America/New_York")),1)
            .values.single().sumOf { it.millisBefore(it.end) } / 60000
        assertEquals(180L,total("2026-11-01"))
        assertEquals(60L,total("2026-03-08"))
    }
}
