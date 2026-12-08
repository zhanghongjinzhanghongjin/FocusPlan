package app.focusplan.data

import app.focusplan.domain.StudyHours

internal const val CURRENT_BACKUP_SCHEMA = 7

internal fun restoredStudyHours(schema: Int, present: Boolean, encoded: String?): StudyHours? {
    if (schema < 7) return null
    require(present) { "备份缺少学习时段设置。" }
    return encoded?.let(StudyHours::decode)
}

internal val timetableBackupTables = listOf("timetable_terms", "timetable_rules", "timetable_exceptions")

internal val backupTables = listOf("tags", "countdowns", "courses", "exam_plans", "tasks",
    "focus_sessions", "timer_state", "purged_completions") + timetableBackupTables

internal data class BackupUpgrade(
    val sourceTables: Set<String>,
    val emptyTables: Set<String>,
    val columns: Map<String, Map<String, Int?>>
)

internal fun backupUpgrade(version: Int): BackupUpgrade {
    require(version in 3..CURRENT_BACKUP_SCHEMA)
    val legacyTables = when (version) {
        3 -> setOf("courses", "exam_plans", "purged_completions")
        4 -> setOf("courses", "exam_plans")
        else -> emptySet()
    }
    val emptyTables = if (version < 6) legacyTables + timetableBackupTables else legacyTables
    val columns = if (version < 5) {
        val task = mapOf("courseId" to null, "examPlanId" to null, "reviewLocked" to 0)
        val focus = mapOf("courseId" to null, "courseTitle" to null)
        mapOf("tasks" to if (version == 3) task + ("deletedAt" to null) else task,
            "timer_state" to focus, "focus_sessions" to focus)
    } else emptyMap()
    return BackupUpgrade(backupTables.toSet() - emptyTables, emptyTables, columns)
}
