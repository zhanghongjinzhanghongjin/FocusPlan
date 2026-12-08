package app.focusplan.domain

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReviewSchedulerTest {
    @Test fun crossesMonthWithFixedWorkAndExistingLoad() {
        val oct31 = LocalDate.of(2026, 10, 31).toEpochDay()
        val nov1 = oct31 + 1
        val inputs = listOf(ReviewChapter(1, "A", 40), ReviewChapter(2, "B", 35, nov1), ReviewChapter(3, "C", 20))
        val result = scheduleReview(oct31, oct31 + 3, 60, listOf(ReviewLoad(oct31, 25)), inputs)
        assertEquals(listOf(oct31, nov1, nov1 + 1), result.days.map { it.day })
        assertEquals(listOf(3L, 2L, 1L), result.days.flatMap { day -> day.chapters.map { it.chapter.key } })
        assertEquals(listOf(15L, 25L, 20L), result.days.map { it.remaining })
        assertTrue(result.canApply)
        assertEquals(result, scheduleReview(oct31, oct31 + 3, 60, listOf(ReviewLoad(oct31, 25)), inputs))
    }

    @Test fun rejectsOversizedChapterAndNoRemainingCapacity() {
        val result = scheduleReview(5, 6, 30, listOf(ReviewLoad(5, 20)),
            listOf(ReviewChapter(1, "超时", 31), ReviewChapter(2, "不足", 11)))
        assertEquals(listOf(ReviewIssue.CHAPTER_TOO_LONG, ReviewIssue.INSUFFICIENT_CAPACITY), result.unscheduled.map { it.issue })
        assertFalse(result.canApply)
    }

    @Test fun fixedDatesDoNotMoveWhenOutsideWindowOrOverloaded() {
        val result = scheduleReview(5, 7, 30, listOf(ReviewLoad(5, 15)),
            listOf(ReviewChapter(1, "固定在考试日", 10, 7), ReviewChapter(2, "固定且超载", 20, 5)))
        assertEquals(listOf(ReviewIssue.BEFORE_EXAM, ReviewIssue.LOCKED_CAPACITY), result.unscheduled.map { it.issue })
        assertEquals(5, result.days.single().day)
        assertEquals(-5, result.days.single().remaining)
        assertFalse(result.canApply)
    }
}
