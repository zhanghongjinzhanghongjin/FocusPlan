package app.focusplan

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.testing.MigrationTestHelper
import app.focusplan.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CourseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val migrations = MigrationTestHelper(instrumentation, FocusDatabase::class.java)

    @Test fun courseIdentityArchiveAndEditingSurviveReopen(): Unit = runBlocking {
        val context = instrumentation.targetContext
        val name = "courses-p1-${System.nanoTime()}.db"
        suspend fun <T> withDb(block: suspend (FocusDatabase) -> T): T {
            val db = FocusDatabase.open(context, name)
            try {
                return block(db)
            } finally {
                db.close()
            }
        }
        try {
            val id = withDb { db ->
                val planner = PlannerRepository(db)
                assertEquals(CourseSaveResult.SAVED, planner.saveCourse(null, "  ＣＳ 101 ", "  2026 秋 ", " 林老师 ", " 选修 ", CourseColor.SKY))
                val course = planner.courses.first().single()
                assertEquals("ＣＳ 101", course.name)
                assertEquals("林老师", course.teacher)
                assertEquals(CourseSaveResult.DUPLICATE, planner.saveCourse(null, "cs  101", "２０２６ 秋", "", "", CourseColor.MINT))
                assertEquals(CourseSaveResult.SAVED, planner.saveCourse(null, "CS 101", "2027 春", "", "", CourseColor.MINT))
                planner.archiveCourse(course.id, true)
                assertEquals(CourseSaveResult.DUPLICATE, planner.saveCourse(null, "cs 101", "2026 秋", "", "", CourseColor.MINT))
                course.id
            }
            withDb { db ->
                val planner = PlannerRepository(db)
                val course = db.planner().course(id)!!
                assertNotNull(course.archivedAt)
                assertEquals(CourseSaveResult.DUPLICATE, planner.saveCourse(id, "CS 101", "2027 春", "", "", CourseColor.OCEAN))
                assertEquals(CourseSaveResult.SAVED, planner.saveCourse(id, "高级算法", course.semester, "", "新备注", CourseColor.OCEAN))
                assertEquals(course.createdAt, db.planner().course(id)?.createdAt)
                assertEquals(course.archivedAt, db.planner().course(id)?.archivedAt)
                planner.archiveCourse(id, false)
                assertNull(db.planner().course(id)?.archivedAt)
                assertEquals("OCEAN", db.planner().course(id)?.color)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun migrationPreservesActiveTimerAndAddsEmptyCourseFields() {
        val context = instrumentation.targetContext
        val name = "courses-migration-${System.nanoTime()}.db"
        try {
            migrations.createDatabase(name, 5).use { db ->
                db.execSQL("INSERT INTO timer_state(id,phase,startedAt,endsAt,durationMs,rounds,mode) VALUES(1,'FOCUS',1000,61000,60000,0,'SINGLE')")
            }
            migrations.runMigrationsAndValidate(name, 6, true, FocusDatabase.MIGRATION_5_6).use { db ->
                db.query("SELECT endsAt,mode,courseId,courseTitle FROM timer_state").use { row ->
                    assertTrue(row.moveToFirst())
                    assertEquals(61000L, row.getLong(0))
                    assertEquals("SINGLE", row.getString(1))
                    assertTrue(row.isNull(2))
                    assertTrue(row.isNull(3))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
