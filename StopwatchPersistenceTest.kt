package app.focusplan

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.FocusDatabase
import app.focusplan.data.SettingsRepository
import app.focusplan.data.TaskEntity
import app.focusplan.data.TimerRepository
import app.focusplan.domain.Phase
import app.focusplan.domain.TimerAction
import app.focusplan.domain.TimerMode
import app.focusplan.reminder.TimerReminderSink
import app.focusplan.reminder.PhaseCompletion
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StopwatchPersistenceTest {
    @Test fun runningAndPausedStatesSurviveDatabaseReopenAndSaveExactlyOnce(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "stopwatch-restore-test.db"
        context.deleteDatabase(name)
        val settings = SettingsRepository(context)
        var now = 10_000L
        val reminders = object : TimerReminderSink {
            override fun arm(end: Long): Unit = fail("Stopwatch has no alarm")
            override fun cancel(end: Long): Unit = fail("Stopwatch has no alarm")
            override fun setRecovery(enabled: Boolean) = Unit
            override suspend fun phaseFinished(completion: PhaseCompletion, settings: app.focusplan.data.UserSettings) = fail("Stopwatch has no deadline")
        }
        suspend fun withTimer(block: suspend (FocusDatabase, TimerRepository) -> Unit) {
            val db = FocusDatabase.open(context, name)
            try {
                block(db, TimerRepository(db, settings, reminders) { now })
            } finally {
                db.close()
            }
        }
        try {
            withTimer { db, timer ->
                app.focusplan.data.PlannerRepository(db).save(TaskEntity(title = "阅读", plannedDay = 0))
                val task = db.planner().tasks().first().single()
                timer.dispatch(TimerAction.Start(task.id, TimerMode.STOPWATCH))
            }
            now = 20_000
            withTimer { _, timer ->
                timer.dispatch(TimerAction.Sync, rearm = true)
                assertEquals(10_000, timer.state.first().elapsed(now))
                timer.dispatch(TimerAction.Pause)
            }
            now = 50_000
            withTimer { db, timer ->
                assertTrue(timer.state.first().paused)
                assertEquals(10_000, timer.state.first().elapsed(now))
                timer.dispatch(TimerAction.Resume)
                now += 3_000
                timer.dispatch(TimerAction.End)
                timer.dispatch(TimerAction.End)
                val session = db.planner().sessions().first().single()
                assertEquals(TimerMode.STOPWATCH.name, session.mode)
                assertTrue(session.completed)
                assertEquals(13_000, session.durationMs)
                assertEquals(10_000, session.startedAt)
                assertEquals(53_000, session.endedAt)
                assertEquals("阅读", session.taskTitle)
                assertEquals(db.planner().tasks().first().single().id, session.taskId)
                assertEquals(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay(), session.day)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
