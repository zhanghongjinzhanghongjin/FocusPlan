package app.focusplan

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.*
import app.focusplan.domain.Phase
import app.focusplan.domain.TimerAction
import app.focusplan.domain.TimerSnapshot
import app.focusplan.reminder.TimerReminderSink
import app.focusplan.reminder.PhaseCompletion
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val databaseName = "focusplan-integration.db"

    @get:Rule
    val migrations = MigrationTestHelper(instrumentation, FocusDatabase::class.java)

    @Test fun tasksEventsAndSessionsSurviveReopenRestoreAndPurge(): Unit = runBlocking {
        context.deleteDatabase(databaseName)
        val today = LocalDate.now().toEpochDay()
        try {
            withDb { db ->
                val repo = PlannerRepository(db)
                assertTrue(repo.saveTag(0, "数学"))
                assertFalse(repo.saveTag(0, "数学"))
                val tag = repo.tags.first().single()
                repo.save(TaskEntity(title = "高数复习", plannedDay = today, tagId = tag.id, dueAt = 2_000))
                val original = repo.tasks.first().single()
                val taskId = original.id
                repo.save(original.copy(title = "复习微积分", plannedDay = today + 1))
                repo.toggleTask(taskId)
                assertNotNull(repo.tasks.first().single().completedAt)
                repo.toggleTask(taskId)
                assertNull(repo.tasks.first().single().completedAt)
                repo.deleteTag(tag.id)
                assertNull(repo.tasks.first().single().tagId)
                repo.save(CountdownEntity(title = "期末考试", type = "EXAM", targetDay = today + 3))
                repo.save(CountdownEntity(title = "答辩", type = "DEFENSE", targetDay = today + 8))
                repo.togglePinned(repo.events.first().last().id)
                db.timer().insert(FocusSessionEntity(startedAt = 1_000, endedAt = 6_000, durationMs = 5_000,
                    completed = false, taskId = taskId, day = today))
            }
            withDb { db ->
                val repo = PlannerRepository(db)
                val task = repo.tasks.first().single()
                assertEquals("复习微积分", task.title)
                assertEquals(today + 1, task.plannedDay)
                assertEquals(2_000L, task.dueAt)
                val event = repo.events.first().first()
                assertEquals("答辩", event.title)
                repo.save(event.copy(title = "项目答辩"))
                assertEquals("项目答辩", repo.events.first().first().title)
                repo.togglePinned(event.id)
                assertEquals("期末考试", repo.events.first().first().title)
                repo.deleteEvent(event.id)
                assertEquals(1, repo.events.first().size)
                repo.toggleTask(task.id)
                val completedAt = requireNotNull(repo.tasks.first().single().completedAt)
                repo.deleteTask(task.id)
                assertTrue(repo.tasks.first().isEmpty())
                assertNotNull(repo.allTasks.first().single().deletedAt)
                assertEquals(listOf(completedAt), repo.completionTimes.first())
                assertEquals(task.id, repo.sessions.first().single().taskId)
                repo.save(task.copy(title = "过期编辑"))
                repo.toggleTask(task.id)
                repo.restoreTask(task.id)
                repo.purgeTask(task.id)
                assertEquals("复习微积分", repo.tasks.first().single().title)
                assertEquals(completedAt, repo.tasks.first().single().completedAt)
                repo.deleteTask(task.id)
                repo.purgeTask(task.id)
                repo.purgeTask(task.id)
                assertTrue(repo.allTasks.first().isEmpty())
                assertEquals(listOf(completedAt), repo.completionTimes.first())
                val session = repo.sessions.first().single()
                assertNull(session.taskId)
                assertEquals("复习微积分", session.taskTitle)
                assertEquals(5_000L, session.durationMs)
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun emptyTrashKeepsActiveTasksAndEveryFocusMode(): Unit = runBlocking {
        context.deleteDatabase(databaseName)
        try {
            withDb { db ->
                val repo = PlannerRepository(db)
                val active = db.planner().saveTask(TaskEntity(title = "保留", plannedDay = 1))
                listOf("STOPWATCH", "SINGLE", "CYCLE").forEach { mode ->
                    val id = db.planner().saveTask(TaskEntity(title = mode, plannedDay = 1))
                    db.timer().insert(FocusSessionEntity(startedAt = 100, endedAt = 700, durationMs = 600,
                        completed = false, taskId = id, day = 1, mode = mode, taskTitle = "原名 $mode"))
                    repo.toggleTask(id)
                    repo.deleteTask(id)
                }
                repo.emptyTrash()
                repo.emptyTrash()
                assertEquals(active, repo.allTasks.first().single().id)
                assertEquals(3, repo.completionTimes.first().size)
                val records = repo.sessions.first()
                assertEquals(setOf("STOPWATCH", "SINGLE", "CYCLE"), records.map { it.mode }.toSet())
                assertEquals(1800L, records.sumOf { it.durationMs })
                assertTrue(records.all { it.taskId == null && it.taskTitle == "原名 ${it.mode}" })
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun upgradesV3TasksAndLinkedSessionsToV4() {
        val name = "focusplan-migrate-v03.db"
        context.deleteDatabase(name)
        try {
            migrations.createDatabase(name, 3).use { db ->
                db.execSQL("INSERT INTO tasks(id,title,description,priority,estimateMinutes,plannedDay,createdAt,completedAt) VALUES(7,'完成','', 'HIGH',25,20000,1,90000)")
                db.execSQL("INSERT INTO focus_sessions(id,startedAt,endedAt,durationMs,completed,taskId,day,mode) VALUES(9,1000,91000,90000,1,7,20000,'STOPWATCH')")
            }
            migrations.runMigrationsAndValidate(name, 4, true, FocusDatabase.MIGRATION_3_4).use { db ->
                db.query("SELECT t.title,t.completedAt,t.deletedAt,s.durationMs,s.mode FROM tasks t JOIN focus_sessions s ON s.taskId=t.id").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("完成", it.getString(0))
                    assertEquals(90000L, it.getLong(1))
                    assertTrue(it.isNull(2))
                    assertEquals(90000L, it.getLong(3))
                    assertEquals("STOPWATCH", it.getString(4))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun restoresExpiredTimerAndCommitsExactlyOneSession(): Unit = runBlocking {
        context.deleteDatabase(databaseName)
        val finished = mutableListOf<PhaseCompletion>()
        val reminders = object : TimerReminderSink {
            override fun arm(end: Long) = Unit
            override fun cancel(end: Long) = Unit
            override fun setRecovery(enabled: Boolean) = Unit
            override suspend fun phaseFinished(completion: PhaseCompletion, settings: app.focusplan.data.UserSettings) { finished += completion }
        }
        try {
            val end = System.currentTimeMillis() - 2_000
            withDb { db ->
                db.timer().save(TimerSnapshot(Phase.FOCUS, end - 60_000, end, null, 60_000, 0, null).entity())
            }
            withDb { db ->
                val timer = TimerRepository(db, SettingsRepository(context), reminders)
                timer.dispatch(TimerAction.Sync)
                timer.dispatch(TimerAction.Sync)
                assertEquals(Phase.SHORT_BREAK, timer.state.first().phase)
                assertEquals(1, timer.state.first().rounds)
                val record = db.planner().sessions().first().single()
                assertEquals(end, record.endedAt)
                assertEquals(60_000L, record.durationMs)
                assertTrue(record.completed)
                assertEquals(listOf(PhaseCompletion(Phase.FOCUS, 60_000L, null, eventId = 1)), finished)
                timer.dispatch(TimerAction.Skip)
                assertEquals(Phase.IDLE, timer.state.first().phase)
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun pausedTimerStaysPausedAfterRestartAndObsoleteAlarmCannotAdvanceResumedTimer(): Unit = runBlocking {
        context.deleteDatabase(databaseName)
        var now = 1_000L
        val alarms = RecordingAlarms()
        try {
            withDb { db ->
                val timer = TimerRepository(db, SettingsRepository(context), alarms) { now }
                timer.dispatch(TimerAction.Start(null, app.focusplan.domain.TimerMode.SINGLE, 60_000))
                assertEquals(setOf(61_000L), alarms.scheduled)
                now += 15_000L
                timer.dispatch(TimerAction.Pause)
                assertTrue(alarms.scheduled.isEmpty())
            }
            withDb { db ->
                val timer = TimerRepository(db, SettingsRepository(context), alarms) { now }
                now = 90_000
                timer.dispatch(TimerAction.Sync, rearm = true)
                assertTrue(alarms.scheduled.isEmpty())
                assertEquals(45_000L, timer.state.first().pausedRemainingMs)
                timer.dispatch(TimerAction.Resume)
                assertEquals(setOf(135_000L), alarms.scheduled)
                alarms.scheduled.clear() // Reboot clears the platform registry.
                timer.dispatch(TimerAction.Sync, rearm = true)
                assertEquals(setOf(135_000L), alarms.scheduled)
                now = 135_001
                timer.dispatch(TimerAction.Sync, alarmDeadline = 61_000)
                assertTrue(db.planner().sessions().first().isEmpty())
                timer.dispatch(TimerAction.Sync, alarmDeadline = 135_000)
                timer.dispatch(TimerAction.Sync, alarmDeadline = 135_000)
                assertEquals(1, alarms.delivered.size)
                assertEquals(1, db.planner().sessions().first().size)
                assertTrue(alarms.scheduled.isEmpty())
                timer.dispatch(TimerAction.Start(null, app.focusplan.domain.TimerMode.SINGLE, 60_000))
                now += 5_000
                timer.dispatch(TimerAction.End)
                assertTrue(alarms.scheduled.isEmpty())
                assertEquals(1, alarms.delivered.size)
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun interruptedDeliveryRetriesAfterReopeningWithoutInsertingAnotherSession(): Unit = runBlocking {
        context.deleteDatabase(databaseName)
        val alarms = RecordingAlarms()
        try {
            withDb { db ->
                db.timer().save(TimerSnapshot(Phase.FOCUS, 10L, 60_010L, durationMs = 60_000,
                    mode = app.focusplan.domain.TimerMode.SINGLE).entity())
                val timer = TimerRepository(db, SettingsRepository(context), alarms) { 75_000L }
                alarms.failDelivery = true
                try {
                    timer.dispatch(TimerAction.Sync, rearm = true)
                    fail("Expected interrupted delivery")
                } catch (_: SimulatedInterruption) {
                    assertEquals(1, db.timer().pendingCompletions().size)
                    assertTrue(alarms.recoveryEnabled)
                    assertEquals(Phase.IDLE, timer.state.first().phase)
                }
            }
            withDb { db ->
                val pendingId = db.timer().pendingCompletions().single().id
                val timer = TimerRepository(db, SettingsRepository(context), alarms) { 90_000L }
                alarms.failDelivery = false
                timer.dispatch(TimerAction.Sync, rearm = true)
                timer.dispatch(TimerAction.Sync, rearm = true)
                assertEquals(pendingId, alarms.delivered.single().eventId)
                assertTrue(db.timer().pendingCompletions().isEmpty())
                assertEquals(1, db.planner().sessions().first().size)
                assertFalse(alarms.recoveryEnabled)
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun migrationFourToFiveKeepsActiveDeadlineAndHistory() {
        val name = "focusplan-migrate-v04.db"
        context.deleteDatabase(name)
        try {
            migrations.createDatabase(name, 4).use { db ->
                db.execSQL("INSERT INTO timer_state(id,phase,startedAt,endsAt,durationMs,rounds) VALUES(1,'FOCUS',7,60007,60000,2)")
                db.execSQL("INSERT INTO focus_sessions(startedAt,endedAt,durationMs,completed,day) VALUES(1,601,600,0,1)")
            }
            migrations.runMigrationsAndValidate(name, 5, true, FocusDatabase.MIGRATION_4_5).use { db ->
                db.query("SELECT endsAt,rounds,(SELECT durationMs FROM focus_sessions),(SELECT COUNT(*) FROM pending_timer_completions) FROM timer_state").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(60_007L, it.getLong(0))
                    assertEquals(2, it.getInt(1))
                    assertEquals(600L, it.getLong(2))
                    assertEquals(0, it.getInt(3))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private class SimulatedInterruption : RuntimeException()

    private class RecordingAlarms : TimerReminderSink {
        val scheduled = mutableSetOf<Long>()
        val delivered = mutableListOf<PhaseCompletion>()
        var failDelivery = false
        var recoveryEnabled = false
        override fun arm(end: Long) { scheduled.add(end) }
        override fun cancel(end: Long) { scheduled.remove(end) }
        override fun setRecovery(enabled: Boolean) { recoveryEnabled = enabled }
        override suspend fun phaseFinished(completion: PhaseCompletion, settings: UserSettings) {
            if (failDelivery) throw SimulatedInterruption()
            delivered.add(completion)
        }
    }

    @Test fun migratesHistoryWithoutDeletingExistingRecords() {
        val name = "focusplan-migration.db"
        context.deleteDatabase(name)
        try {
            migrations.createDatabase(name, 1).use { db ->
                db.execSQL("INSERT INTO focus_sessions (startedAt, endedAt, durationMs, completed, day) VALUES (1, 1001, 1000, 0, 1)")
            }
            migrations.runMigrationsAndValidate(name, 2, true, FocusDatabase.MIGRATION_1_2).use { db ->
                db.query("SELECT durationMs, taskTitle FROM focus_sessions").use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertEquals(1_000L, rows.getLong(0))
                    assertTrue(rows.isNull(1))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun upgradesExistingPlansAllDayEventsSessionsAndPausedCycle() {
        val name = "focusplan-migrate-v02.db"
        context.deleteDatabase(name)
        try {
            migrations.createDatabase(name, 2).use { db ->
                db.execSQL("INSERT INTO tags(id,name) VALUES (3,'数学')")
                db.execSQL("INSERT INTO tasks(id,title,description,tagId,priority,estimateMinutes,plannedDay,createdAt) VALUES (7,'复习','',3,'HIGH',25,20000,1)")
                db.execSQL("INSERT INTO countdowns(id,title,type,targetDay,notes,pinned,createdAt) VALUES (8,'期末','EXAM',20060,'',1,2)")
                db.execSQL("INSERT INTO focus_sessions(id,startedAt,endedAt,durationMs,completed,taskId,day,taskTitle) VALUES (9,1000,91000,90000,1,7,20000,'复习')")
                db.execSQL("INSERT INTO timer_state(id,phase,startedAt,pausedRemainingMs,durationMs,rounds,taskId) VALUES (1,'FOCUS',100,60000,90000,2,7)")
            }
            migrations.runMigrationsAndValidate(name, 3, true, FocusDatabase.MIGRATION_2_3).use { db ->
                db.query("SELECT t.id,g.name,c.targetDay,c.targetMinute,s.mode,s.durationMs,r.mode,r.rounds,r.pausedRemainingMs,r.elapsedMs,r.runningSince FROM tasks t JOIN tags g ON g.id=t.tagId JOIN focus_sessions s ON s.taskId=t.id JOIN timer_state r ON r.taskId=t.id CROSS JOIN countdowns c").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(7L, it.getLong(0))
                    assertEquals("数学", it.getString(1))
                    assertEquals(20060L, it.getLong(2))
                    assertTrue(it.isNull(3))
                    assertEquals("CYCLE", it.getString(4))
                    assertEquals(90000L, it.getLong(5))
                    assertEquals("CYCLE", it.getString(6))
                    assertEquals(2, it.getInt(7))
                    assertEquals(60000L, it.getLong(8))
                    assertEquals(0L, it.getLong(9))
                    assertTrue(it.isNull(10))
                    assertFalse(it.moveToNext())
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun courseSnapshotSurvivesRenameArchiveTaskPurgeAndDatabaseReopen(): Unit = runBlocking {
        val name = "course-timer-test.db"
        context.deleteDatabase(name)
        val settings = SettingsRepository(context)
        val alarms = RecordingAlarms()
        var now = 1000L
        var courseId = 0L
        try {
            val first = FocusDatabase.open(context, name)
            try {
                val repo = PlannerRepository(first)
                assertEquals(CourseSaveResult.SAVED, repo.saveCourse(null, "原课名", "秋", "", "", CourseColor.SKY))
                courseId = repo.courses.first().single().id
                val task = first.planner().saveTask(TaskEntity(title = "关联任务", plannedDay = 20, courseId = courseId))
                val timer = TimerRepository(first, settings, alarms) { now }
                timer.dispatch(TimerAction.Start(task, app.focusplan.domain.TimerMode.SINGLE, 60000))
                assertEquals("原课名", first.timer().read()?.courseTitle)
                now = 2000
                timer.dispatch(TimerAction.Pause)
                repo.saveCourse(courseId, "新课名", "秋", "", "", CourseColor.SKY)
                repo.archiveCourse(courseId, true)
                repo.deleteTask(task)
                repo.purgeTask(task)
            } finally {
                first.close()
            }
            val second = FocusDatabase.open(context, name)
            try {
                val timer = TimerRepository(second, settings, alarms) { now }
                assertEquals(courseId, second.timer().read()?.courseId)
                timer.dispatch(TimerAction.Resume)
                now = requireNotNull(timer.state.first().endsAt)
                timer.dispatch(TimerAction.Sync, alarmDeadline = now)
                timer.dispatch(TimerAction.Sync, alarmDeadline = now)
                val record = second.planner().sessions().first().single()
                assertEquals(courseId, record.courseId)
                assertEquals("原课名", record.courseTitle)
                assertNull(record.taskId)
                assertNull(second.timer().read()?.courseId)
            } finally {
                second.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private suspend fun withDb(block: suspend (FocusDatabase) -> Unit) {
        val database = FocusDatabase.open(context, databaseName)
        try {
            block(database)
        } finally {
            database.close()
        }
    }
}
