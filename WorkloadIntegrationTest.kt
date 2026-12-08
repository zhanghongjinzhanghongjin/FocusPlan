package app.focusplan

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.*
import app.focusplan.domain.*
import java.io.File
import java.time.ZonedDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkloadIntegrationTest {
    @Test fun realPreferencesReopenAndRoomTasksExcludeTrashAndCompletions(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(ctx.cacheDir,"workload-${System.nanoTime()}.preferences_pb")
        val db = Room.inMemoryDatabaseBuilder(ctx,FocusDatabase::class.java).build()
        var job = SupervisorJob()
        fun settings() = SettingsRepository(PreferenceDataStoreFactory.create(scope=CoroutineScope(Dispatchers.IO+job)) { file })
        try {
            val now = ZonedDateTime.parse("2026-12-02T08:00:00+08:00")
            val hours = StudyHours.decode("3,480,540;3,600,660")
            val first = settings()
            assertNull(first.settings.first().studyHours)
            first.setStudyHours(hours)
            job.cancelAndJoin()
            job = SupervisorJob()
            val reopened = settings()
            assertEquals(hours,reopened.settings.first().studyHours)
            val day = now.toLocalDate().toEpochDay()
            val task = TaskEntity(title="章节",plannedDay=day,estimateMinutes=30)
            val dao = db.planner()
            val event = dao.saveEvent(CountdownEntity(title="考试",type="EXAM",targetDay=day+1))
            val plan = dao.insertExamPlan(ExamPlanEntity(countdownId=event,courseId=null,title="考试",examDay=day+1,reviewStartDay=day,dailyMinutes=60))
            dao.saveTask(task.copy(examPlanId=plan))
            dao.saveTask(task.copy(title="回收",deletedAt=1))
            dao.saveTask(task.copy(title="完成",completedAt=1))
            val report = WorkloadRepository(db,reopened).reports(flowOf(now)).first()
            assertEquals(30L,report.week.needed)
            assertEquals(120L,report.week.capacity)
            assertEquals(plan,report.dates.single().planId)
            assertEquals(plan,report.week.planned.single().examPlanId)
            val id = dao.saveTask(task.copy(title = "普通任务", plannedDay = day+1, estimateMinutes = 60))
            val repo = WorkloadRepository(db,reopened)
            val before = dao.task(id)
            val suggestion = requireNotNull(repo.reports(flowOf(now)).first().week.suggestMove(now.zone))
            assertEquals(id,suggestion.task.id)
            assertEquals(before,dao.task(id)) // Viewing or abandoning a preview writes nothing.
            reopened.setStudyHours(null)
            assertFalse(repo.confirm(suggestion,now))
            assertEquals(before,dao.task(id))
            reopened.setStudyHours(hours)
            assertTrue(repo.confirm(suggestion,now))
            assertEquals(before?.copy(plannedDay = suggestion.target),dao.task(id))
            assertFalse(repo.confirm(suggestion,now))
        } finally {
            job.cancelAndJoin()
            db.close()
            file.delete()
        }
    }
}
