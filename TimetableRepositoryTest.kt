package app.focusplan

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.*
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimetableRepositoryTest {
    @Test fun rejectsRealOccurrenceConflictsAndRollsBackCrossTermWrites(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FocusDatabase::class.java).build()
        try {
            val monday = LocalDate.of(2026, 11, 30).toEpochDay()
            val planner = PlannerRepository(db)
            planner.saveCourse(null, "数据库", "秋", "", "", CourseColor.LAVENDER)
            val course = planner.courses.first().single()
            val repo = TimetableRepository(db)
            repo.saveTerm(TimetableTermEntity(name = "秋", firstDay = monday, lastDay = monday + 27))
            repo.saveTerm(TimetableTermEntity(name = "短学期", firstDay = monday + 7, lastDay = monday + 20))
            val (short, autumn) = repo.data.first().terms
            val rule = TimetableRuleEntity(termId = autumn.id, courseId = course.id, weekday = 1,
                startMinute = 540, endMinute = 600, location = "A", firstWeek = 1, lastWeek = 4, repetition = "ODD")
            repo.saveRule(rule)
            val stored = repo.data.first().rules.single()
            repo.saveRule(rule.copy(termId = short.id, weekday = 2, startMinute = 570, endMinute = 650, lastWeek = 2, repetition = "EVERY"))
            val good = TimetableExceptionEntity(ruleId = stored.id, originalDay = monday, kind = "MOVE",
                targetDay = monday + 8, targetStartMinute = 650, targetEndMinute = 700)
            repo.saveException(good)
            val before = repo.data.first()
            assertTrue(runCatching { repo.saveException(good.copy(targetStartMinute = 649)) }.isFailure)
            assertEquals(before, repo.data.first())
            assertTrue(before.classes(monday, monday).isEmpty())
            assertEquals(listOf(570, 650), before.classes(monday + 8, monday + 8).map { it.startMinute })
            repo.restoreOccurrence(stored.id, monday)
            repo.saveException(TimetableExceptionEntity(ruleId = stored.id, originalDay = monday, kind = "CANCEL"))
            assertTrue(repo.data.first().classes(monday, monday).isEmpty())
            repo.restoreOccurrence(stored.id, monday)
            assertEquals(540, repo.data.first().classes(monday, monday).single().startMinute)
        } finally {
            db.close()
        }
    }
}
