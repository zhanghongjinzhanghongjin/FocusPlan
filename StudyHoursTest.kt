package app.focusplan.domain
import org.junit.Assert.*
import org.junit.Test

class StudyHoursTest {
    @Test fun weeklySlotsRoundTripIncludingRestAndAdjacentIntervals() {
        val slots = (1..7).map { StudySlot(it, 600, 660) } + StudySlot(6, 660, 720)
        val edited = StudyHours(slots.filterNot { it.weekday == 4 }.map { if (it.weekday == 1) it.copy(start = 595) else it })
        assertEquals(edited.slots.toSet(), StudyHours.decode(edited.encode()).slots.toSet())
        assertEquals(emptyList<StudySlot>(), StudyHours.decode("").slots)
    }
    @Test fun rejectsBadDaysTimesAndOverlap() {
        for (value in listOf("8,1,2", "1,2,2", "1,3,2", "1,0,1441", "7,30,70;7,69,80")) {
            assertTrue(runCatching { StudyHours.decode(value) }.isFailure)
        }
    }
    @Test fun batchIsAtomicAndSupportsSingleDayEditsAndRest() {
        val base = StudyHours(emptyList()).addToDays((1..5).toSet(), 900, 960)
        val mixed = base.addToDays(setOf(6,7), 540, 600).addToDays(setOf(6), 720, 780)
        assertEquals(mixed, mixed.addToDays(setOf(1), 900, 960))
        assertTrue(runCatching { mixed.addToDays(setOf(5,6), 570, 630) }.isFailure)
        assertEquals(8, mixed.slots.size)
        assertEquals(6, mixed.restDays(setOf(6)).slots.size)
        assertEquals("", mixed.restDays((1..7).toSet()).encode())
    }
}
