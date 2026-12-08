package app.focusplan

import android.content.ContextWrapper
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.*
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupTest {
    @Test fun restoresLinkedRecordsAndPreferencesAndRollsBackInvalidRows(): Unit = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "backup-test-${System.nanoTime()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(target) {
            override fun getFilesDir(): File = directory
        }
        val job = SupervisorJob()
        val settings = SettingsRepository(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            File(directory, "test.preferences_pb")
        })
        val db = Room.inMemoryDatabaseBuilder(target, FocusDatabase::class.java).build()
        try {
            val backups = BackupRepository(isolated, db, settings)
            val dao = db.planner()
            val planner = PlannerRepository(db)
            assertEquals(CourseSaveResult.SAVED, planner.saveCourse(null, "线性代数", "2026 秋", "", "", CourseColor.SKY))
            val course = planner.courses.first().single()
            val tag = dao.saveTag(TagEntity(name = "数学"))
            val task = dao.saveTask(TaskEntity(title = "复习", tagId = tag, plannedDay = 10))
            val countdown = dao.saveEvent(CountdownEntity(title = "考试", type = "EXAM", targetDay = 11, targetMinute = 600))
            db.openHelper.writableDatabase.execSQL(
                "INSERT INTO exam_plans(id,countdownId,courseId,title,examDay,reviewStartDay,dailyMinutes) VALUES(1,?,?, '考试',11,9,60)",
                arrayOf(countdown, course.id)
            )
            dao.saveTask(dao.task(task)!!.copy(courseId = course.id, examPlanId = 1L, reviewLocked = true))
            val historical = dao.saveTask(TaskEntity(title = "已完成的未关联章节", plannedDay = 9, examPlanId = 1L, completedAt = 900L))
            db.timer().insert(FocusSessionEntity(startedAt = 1, endedAt = 8001, durationMs = 8000,
                completed = true, taskId = task, day = 10, mode = "STOPWATCH", courseId = course.id, courseTitle = course.name))
            db.timer().save(TimerStateEntity(phase = "FOCUS", startedAt = 1, endsAt = null,
                pausedRemainingMs = null, durationMs = 0, rounds = 0, taskId = task, mode = "STOPWATCH", elapsedMs = 20,
                courseId = course.id, courseTitle = course.name))
            val timetable = TimetableRepository(db)
            timetable.saveTerm(TimetableTermEntity(name = "秋", firstDay = 4, lastDay = 31))
            val term = timetable.data.first().terms.single()
            timetable.saveRule(TimetableRuleEntity(termId = term.id, courseId = course.id, weekday = 1,
                startMinute = 540, endMinute = 600, location = "A", firstWeek = 1, lastWeek = 4, repetition = "EVERY"))
            val rule = timetable.data.first().rules.single()
            timetable.saveException(TimetableExceptionEntity(ruleId = rule.id, originalDay = 4, kind = "CANCEL"))
            timetable.saveException(TimetableExceptionEntity(ruleId = rule.id, originalDay = 11, kind = "MOVE",
                targetDay = 18, targetStartMinute = 600, targetEndMinute = 660, targetLocation = ""))
            val expectedTimetable = timetable.data.first()
            settings.setProfile("明月", "moon")
            val hours = app.focusplan.domain.StudyHours.decode("1,1140,1320;6,540,720;6,840,1080")
            settings.setStudyHours(hours)

            val file = File(directory, "test.fpbackup")
            val uri = Uri.fromFile(file)
            backups.export(uri, true)
            dao.moveToTrash(task, 12000)
            timetable.restoreOccurrence(rule.id, 4)
            settings.setProfile("小林", "leaf")
            settings.setStudyHours(app.focusplan.domain.StudyHours(emptyList()))
            backups.restore(backups.preview(uri))
            assertEquals("明月", settings.settings.first().nickname)
            assertEquals(hours, settings.settings.first().studyHours)
            assertEquals(tag, dao.task(task)?.tagId)
            assertEquals(600, dao.events().first().single().targetMinute)
            assertEquals(task, dao.sessions().first().single().taskId)
            assertEquals("STOPWATCH", dao.sessions().first().single().mode)
            assertEquals(20L, db.timer().read()?.elapsedMs)
            assertEquals(course.name, db.timer().read()?.courseTitle)
            assertEquals(course.id, dao.task(task)?.courseId)
            assertEquals(1L, dao.task(task)?.examPlanId)
            assertEquals(true, dao.task(task)?.reviewLocked)
            assertEquals(course.name, dao.sessions().first().single().courseTitle)
            assertNull(dao.task(historical)?.courseId)
            assertEquals(900L, dao.task(historical)?.completedAt)
            assertEquals(expectedTimetable, timetable.data.first())
            assertEquals(listOf(540, 600), timetable.data.first().classes(18, 18).map { it.startMinute })
            assertEquals("", timetable.data.first().classes(18, 18).last().location)

            val previous = backups.preview(null)
            assertEquals(12000L, previous.payload.getJSONObject("tables").getJSONArray("tasks").getJSONObject(0).getLong("deletedAt"))
            val invalid = backups.preview(uri)
            invalid.payload.getJSONObject("tables").getJSONArray("tasks").getJSONObject(0).put("priority", "invalid")
            assertTrue(runCatching { backups.restore(invalid) }.isFailure)
            assertEquals("复习", dao.task(task)?.title)
            assertEquals("明月", settings.settings.first().nickname)

            val invalidMove = backups.preview(uri)
            invalidMove.payload.getJSONObject("tables").getJSONArray("timetable_exceptions")
                .getJSONObject(1).put("targetStartMinute", 599)
            assertTrue(runCatching { backups.restore(invalidMove) }.isFailure)
            assertEquals(expectedTimetable, timetable.data.first())
            assertEquals(course.name, db.timer().read()?.courseTitle)

            backups.restore(previous)
            backups.recover()
            assertEquals(12000L, dao.task(task)?.deletedAt)
            assertEquals(listOf(historical), dao.tasks().first().map { it.id })
            assertEquals("小林", settings.settings.first().nickname)
            assertEquals(emptyList<app.focusplan.domain.StudySlot>(), settings.settings.first().studyHours?.slots)
            assertEquals(task, dao.sessions().first().single().taskId)
            assertEquals(listOf("MOVE"), timetable.data.first().exceptions.map { it.kind })
            val legacy = JSONObject(file.readText())
            val payload = JSONObject(legacy.getString("payload")).put("schema", 6)
            payload.getJSONObject("settings").remove("studyHours")
            val schema6 = File(directory, "v06-p2.fpbackup")
            schema6.writeText(envelope(legacy, payload.toString()))
            backups.restore(backups.preview(Uri.fromFile(schema6)))
            assertNull(settings.settings.first().studyHours)
            assertEquals(expectedTimetable,timetable.data.first())
            payload.put("schema", 5)
            val oldTables = payload.getJSONObject("tables")
            timetableBackupTables.forEach { oldTables.remove(it) }
            val schema5 = File(directory, "v05-p1.fpbackup")
            schema5.writeText(envelope(legacy, payload.toString()))
            backups.restore(backups.preview(Uri.fromFile(schema5)))
            assertTrue(timetable.data.first().terms.isEmpty())
            assertEquals(course.id, dao.task(task)?.courseId)
            assertEquals(1L, dao.task(task)?.examPlanId)
            assertEquals(course.name, db.timer().read()?.courseTitle)
            assertEquals(course.name, dao.sessions().first().single().courseTitle)
            payload.put("schema", 3)
            oldTables.remove("courses")
            oldTables.remove("exam_plans")
            for (table in listOf("tasks", "timer_state", "focus_sessions")) {
                val rows = oldTables.getJSONArray(table)
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    listOf("courseId", "courseTitle", "examPlanId", "reviewLocked").forEach { row.remove(it) }
                }
            }
            val schema4 = payload.toString().let { JSONObject(it).put("schema", 4).toString() }
            val schema4File = File(directory, "v04.fpbackup")
            schema4File.writeText(envelope(legacy, schema4))
            assertEquals(course, planner.courses.first().single())
            backups.restore(backups.preview(Uri.fromFile(schema4File)))
            assertTrue(planner.courses.first().isEmpty())
            assertNull(dao.task(task)?.courseId)
            assertTrue(timetable.data.first().rules.isEmpty())
            assertEquals(20L, db.timer().read()?.elapsedMs)
            oldTables.remove("purged_completions")
            val oldTasks = oldTables.getJSONArray("tasks")
            for (index in 0 until oldTasks.length()) oldTasks.getJSONObject(index).remove("deletedAt")
            listOf("accent", "sound", "tone").forEach { payload.getJSONObject("settings").remove(it) }
            val oldFile = File(directory, "v02.fpbackup")
            oldFile.writeText(envelope(legacy, payload.toString()))
            settings.setAccent(Accent.OCEAN)
            backups.restore(backups.preview(Uri.fromFile(oldFile)))
            assertEquals(Accent.MINT, settings.settings.first().accent)
            assertNull(dao.task(task)?.deletedAt)
            assertTrue(timetable.data.first().exceptions.isEmpty())
            assertEquals(8000L, dao.sessions().first().single().durationMs)
            file.writeText(file.readText().replace("STOPWATCH", "STOPWATCX"))
            assertTrue(runCatching { backups.preview(uri) }.isFailure)
        } finally {
            db.close()
            job.cancelAndJoin()
            directory.deleteRecursively()
        }
    }

    private fun envelope(wrapper: JSONObject, payload: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it) }
        return JSONObject(wrapper.toString()).put("payload", payload).put("sha256", digest).toString()
    }
}
