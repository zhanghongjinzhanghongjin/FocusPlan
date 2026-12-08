package app.focusplan

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.*
import app.focusplan.domain.StudyTotals
import app.focusplan.domain.StudyWindow
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StudyAnalyticsTest {
    @Test fun analyticsKeepsArchivedCourseAndPurgedHistoryAcrossDayBoundaries(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FocusDatabase::class.java).build()
        try {
            val date = LocalDate.of(2026, 3, 8)
            val today = date.toEpochDay()
            val zone = ZoneId.of("America/New_York")
            val begin = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            assertEquals(23 * 60 * 60 * 1_000L, end - begin)
            val dao = db.planner()
            val repo = PlannerRepository(db)
            repo.saveCourse(null, "旧课程名称", "春", "", "", CourseColor.LAVENDER)
            val course = repo.courses.first().single()
            val taskId = dao.saveTask(TaskEntity(title = "将永久删除", plannedDay = today, completedAt = begin, courseId = course.id))
            dao.saveTask(TaskEntity(title = "前一天计划", plannedDay = today - 1, completedAt = end - 1, courseId = course.id))
            dao.saveTask(TaskEntity(title = "实际完成在次日", plannedDay = today, completedAt = end, courseId = course.id))
            dao.saveTask(TaskEntity(title = "今天仍待完成", plannedDay = today, courseId = course.id))
            dao.saveTask(TaskEntity(title = "回收站完成", plannedDay = today, completedAt = begin + 1, deletedAt = begin + 2))
            db.timer().insert(FocusSessionEntity(startedAt = begin - 20_000, endedAt = begin + 30_000,
                durationMs = 45_000, completed = true, taskId = taskId, day = today, courseId = course.id, courseTitle = course.name))
            db.timer().insert(FocusSessionEntity(startedAt = begin, endedAt = begin + 60_000,
                durationMs = 30_000, completed = false, taskId = null, day = today))
            repo.saveCourse(course.id, "当前课程名称", "春", "", "", CourseColor.LAVENDER)
            repo.archiveCourse(course.id, true)
            repo.deleteTask(taskId)
            repo.purgeTask(taskId)
            val snapshot = StudyAnalyticsRepository(db).observe(today, zone).first()
            assertEquals(StudyTotals(75_000, 1, 2, 1, 3), snapshot.analysis.totals.getValue(StudyWindow.DAY))
            assertEquals("当前课程名称", snapshot.courses.getValue(course.id).name)
            assertEquals("旧课程名称", dao.sessions().first().single { it.courseId == course.id }.courseTitle)
            assertNull(dao.sessions().first().single { it.courseId == course.id }.taskId)
            val groups = snapshot.analysis.courses.getValue(StudyWindow.DAY).associateBy { it.courseId }
            assertEquals(0.6, groups.getValue(course.id).share!!, 0.0001)
            assertEquals(0.4, groups.getValue(null).share!!, 0.0001)
        } finally {
            db.close()
        }
    }
}
