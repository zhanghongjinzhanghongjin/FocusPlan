package app.focusplan

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.FocusDatabase
import app.focusplan.data.TimetableRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimetableMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val migrations = MigrationTestHelper(instrumentation, FocusDatabase::class.java)

    @Test fun opensEveryOldVersionWithProductionMigrationChain(): Unit = runBlocking {
        val context = instrumentation.targetContext
        for (version in 1..6) {
            val name = "timetable-migration-$version-${System.nanoTime()}.db"
            try {
                migrations.createDatabase(name, version).use { sql ->
                    sql.execSQL("INSERT INTO tasks(id,title,description,priority,estimateMinutes,plannedDay,createdAt) VALUES (2,'study','','HIGH',15,100,1)")
                    if (version == 6) {
                        sql.execSQL("INSERT INTO courses(id,name,normalizedName,semester,normalizedSemester,notes,color,createdAt) VALUES (3,'Math','math','Fall','fall','','LAVENDER',1)")
                        sql.execSQL("INSERT INTO exam_plans(id,courseId,title,examDay,reviewStartDay,dailyMinutes) VALUES (4,3,'Exam',110,100,60)")
                        sql.execSQL("UPDATE tasks SET courseId=3,examPlanId=4,deletedAt=250 WHERE id=2")
                        sql.execSQL("INSERT INTO timer_state(id,phase,startedAt,pausedRemainingMs,durationMs,rounds,taskId,courseId,courseTitle) VALUES (1,'FOCUS',1,500,1000,1,2,3,'Timer snapshot')")
                        sql.execSQL("INSERT INTO focus_sessions(id,startedAt,endedAt,durationMs,completed,taskId,day,courseId,courseTitle) VALUES (5,1,101,100,0,2,100,3,'Focus snapshot')")
                    }
                }
                val db = FocusDatabase.open(context, name)
                try {
                    val sql = db.openHelper.writableDatabase
                    assertEquals(7, sql.version)
                    val result = TimetableRepository(db).data.first()
                    assertTrue(result.terms.isEmpty() && result.rules.isEmpty() && result.exceptions.isEmpty())
                    val task = db.planner().task(2)
                    assertEquals("study", task?.title)
                    if (version == 6) {
                        assertEquals(3L, task?.courseId)
                        assertEquals(4L, task?.examPlanId)
                        assertEquals(250L, task?.deletedAt)
                        assertEquals("Math", db.planner().course(3)?.name)
                        assertEquals("Exam", db.planner().examPlan(4)?.title)
                        assertEquals("Timer snapshot", db.timer().read()?.courseTitle)
                        assertEquals(500L, db.timer().read()?.pausedRemainingMs)
                        assertEquals("Focus snapshot", db.planner().sessions().first().single().courseTitle)
                    }
                    sql.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
                } finally {
                    db.close()
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }
}
