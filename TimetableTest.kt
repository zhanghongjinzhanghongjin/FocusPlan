package app.focusplan.domain

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TimetableTest {
    private val monday = LocalDate.of(2026, 11, 30).toEpochDay()
    private val term = TeachingTerm(1, monday + 2, monday + 28)
    private val rule = ClassRule(2, 1, 20, 3, 540, 600, "A", 1, 4, TeachingRepeat.ODD)

    @Test fun partialFirstWeekAndParityStayAnchoredToMonday() {
        assertNull(teachingWeek(term, monday))
        assertEquals(1, teachingWeek(term, monday + 2))
        assertEquals(2, teachingWeek(term, monday + 7))
        assertNull(teachingWeek(term, monday + 29))
        fun days(repeat: TeachingRepeat) = expandClasses(listOf(term), listOf(rule.copy(repeat = repeat)), emptyList(), monday, monday + 28)
            .map { it.day - monday }
        assertEquals(listOf(2L, 16L), days(TeachingRepeat.ODD))
        assertEquals(listOf(9L, 23L), days(TeachingRepeat.EVEN))
        assertEquals(listOf(2L, 9L, 16L, 23L), days(TeachingRepeat.EVERY))
    }

    @Test fun cancelledAndCrossWeekOccurrencesOnlyAppearAtEffectiveDates() {
        val move = ClassException(2, monday + 2, ExceptionKind.MOVE, monday + 8, 645, 700)
        val cancel = ClassException(2, monday + 16, ExceptionKind.CANCEL)
        assertTrue(move.isValidFor(rule, term))
        assertTrue(cancel.isValidFor(rule, term))
        assertFalse(move.copy(targetDay = monday - 1).isValidFor(rule, term))
        assertTrue(expandClasses(listOf(term), listOf(rule), listOf(move, cancel), monday, monday + 6).isEmpty())
        val instance = expandClasses(listOf(term), listOf(rule), listOf(move, cancel), monday + 7, monday + 14).single()
        assertEquals(monday + 8, instance.day)
        assertEquals(monday + 2, instance.originalDay)
        assertEquals("A", instance.location)
        assertTrue(instance.moved)
    }

    @Test fun sameDayMoveChecksConflictsAcrossOverlappingTermsAndAllowsTouchingSlots() {
        val other = TeachingTerm(9, monday - 14, monday + 21)
        val second = rule.copy(id = 3, termId = 9, courseId = 30, startMinute = 600, endMinute = 700,
            lastWeek = 5, repeat = TeachingRepeat.EVERY)
        val day = monday + 2
        fun conflict(changes: List<ClassException>) =
            firstClassConflict(expandClasses(listOf(term, other), listOf(rule, second), changes, day, day))
        assertNull(conflict(emptyList()))
        val move = ClassException(2, day, ExceptionKind.MOVE, day, 590, 610, "")
        assertTrue(move.isValidFor(rule, term))
        assertNotNull(conflict(listOf(move)))
        assertEquals("", conflict(listOf(move))!!.first.location)
        assertNull(conflict(listOf(ClassException(2, day, ExceptionKind.CANCEL))))
    }
}
