package app.focusplan

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.*
import app.focusplan.domain.ReviewChapter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExamPlanTest {
    @Test fun reviewPreviewIsTransactionalIdempotentAndKeepsFixedTasksAndHistory(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "exam-plan-${System.nanoTime()}.db"
        val db = FocusDatabase.open(context, name)
        try {
            val dao = db.planner()
            val planning = PlannerRepository(db)
            val exams = ExamPlanRepository(db)
            val eventId = dao.saveEvent(CountdownEntity(title = "线代期末", type = "EXAM", targetDay = 105))
            planning.saveCourse(null, "线代", "秋", "", "", CourseColor.SKY)
            val course = planning.courses.first().single()
            val draft = ReviewDraft(null, eventId, course.id, 100, 60, emptyList(),
                listOf(ReviewChapter(-1, "矩阵", 40), ReviewChapter(-2, "向量", 20)))
            val stale = exams.preview(draft, 100)
            assertTrue(dao.tasks().first().isEmpty())
            val load = dao.saveTask(TaskEntity(title = "其他任务", plannedDay = 100, estimateMinutes = 30))
            assertTrue(runCatching { exams.apply(stale, 100) }.exceptionOrNull() is ReviewChanged)
            assertTrue(dao.examPlans().first().isEmpty())
            val ready = exams.preview(draft, 100)
            val id = exams.apply(ready, 100)
            assertTrue(runCatching { exams.apply(ready, 100) }.exceptionOrNull() is ReviewChanged)
            var chapters = dao.tasks().first().filter { it.examPlanId == id }
            assertEquals(2, chapters.size)
            assertTrue(chapters.all { it.courseId == course.id })
            val matrix = chapters.single { it.title == "矩阵" }
            val vector = chapters.single { it.title == "向量" }
            assertEquals(101L, matrix.plannedDay)
            assertEquals(100L, vector.plannedDay)
            planning.toggleTask(matrix.id)
            planning.save(vector.copy(plannedDay = 102, reviewLocked = true))
            planning.deleteTask(load)
            chapters = dao.tasks().first().filter { it.examPlanId == id }
            val pending = chapters.single { it.completedAt == null }
            val savedPlan = requireNotNull(dao.examPlan(id))
            val edit = ReviewDraft(savedPlan, eventId, null, 100, 60, listOf(pending),
                listOf(ReviewChapter(pending.id, pending.title, pending.estimateMinutes), ReviewChapter(-1, "特征值", 30)))
            val rearrange = exams.preview(edit, 100)
            assertEquals(0L, rearrange.schedule.days.sumOf { it.occupied })
            exams.apply(rearrange, 100)
            val updated = dao.tasks().first().filter { it.examPlanId == id }
            assertEquals(3, updated.size)
            assertEquals(course.id, updated.single { it.id == matrix.id }.courseId)
            assertTrue(updated.filter { it.id != matrix.id }.all { it.courseId == null })
            assertEquals(101L, updated.single { it.id == matrix.id }.plannedDay)
            assertEquals(102L, updated.single { it.id == vector.id }.plannedDay)
            planning.save(requireNotNull(dao.countdown(eventId)).copy(title = "线代改期", targetDay = 106))
            assertEquals(106L, dao.examPlan(id)?.examDay)
            planning.deleteEvent(eventId)
            assertNull(dao.examPlan(id)?.countdownId)
            assertEquals("线代改期", dao.examPlan(id)?.title)
            assertEquals(3, dao.tasks().first().count { it.examPlanId == id })
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun courseChangeWithoutReplanningKeepsHistoryAndReconcilesReturnedTasks(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "exam-course-${System.nanoTime()}.db"
        val db = FocusDatabase.open(context, name)
        try {
            val dao = db.planner()
            val planner = PlannerRepository(db)
            val exams = ExamPlanRepository(db)
            planner.saveCourse(null, "数据库原理", "秋", "", "", CourseColor.SKY)
            val course = planner.courses.first().single()
            val plan = dao.insertExamPlan(ExamPlanEntity(countdownId = null, courseId = null,
                title = "数据库考试", examDay = 100, reviewStartDay = 90, dailyMinutes = 60))
            val open = dao.saveTask(TaskEntity(title = "复习", plannedDay = 95, estimateMinutes = 30, examPlanId = plan, reviewLocked = true))
            val done = dao.saveTask(TaskEntity(title = "历史", plannedDay = 91, completedAt = 123, examPlanId = plan))
            val trashed = dao.saveTask(TaskEntity(title = "回收站", plannedDay = 92, deletedAt = 321, examPlanId = plan))
            db.timer().insert(FocusSessionEntity(startedAt = 1, endedAt = 1001, durationMs = 1000, completed = true,
                taskId = done, day = 91, courseTitle = "历史快照"))
            val before = dao.task(open)!!
            val history = dao.task(done)!!
            val trash = dao.task(trashed)!!
            val session = planner.sessions.first().single()
            exams.changeCourse(plan, null, course.id)
            assertEquals(course.id, dao.examPlan(plan)?.courseId)
            assertEquals(before.copy(courseId = course.id), dao.task(open))
            assertEquals(history, dao.task(done))
            assertEquals(trash, dao.task(trashed))
            assertEquals(session, planner.sessions.first().single())
            assertTrue(runCatching { exams.changeCourse(plan, null, null) }.exceptionOrNull() is ReviewChanged)
            planner.save(history.copy(title = "历史修改", courseId = course.id))
            assertEquals(history.copy(title = "历史修改"), dao.task(done))
            planner.toggleTask(done)
            assertNull(dao.task(done)?.completedAt)
            assertEquals(course.id, dao.task(done)?.courseId)
            planner.restoreTask(trashed)
            assertEquals(trash.copy(courseId = course.id, deletedAt = null), dao.task(trashed))
            assertEquals(session, planner.sessions.first().single())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
