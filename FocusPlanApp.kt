package app.focusplan

import android.app.Application
import app.focusplan.data.*
import app.focusplan.reminder.TimerReminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class FocusPlanApp : Application() {
    internal val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val database by lazy { FocusDatabase.open(this) }
    internal val settings by lazy { SettingsRepository(this) }
    internal val planner by lazy { PlannerRepository(database) }
    internal val analytics by lazy { StudyAnalyticsRepository(database) }
    internal val timetable by lazy { TimetableRepository(database) }
    internal val examPlans by lazy { ExamPlanRepository(database) }
    internal val backups by lazy { BackupRepository(this, database, settings) }
    internal val reminders by lazy { TimerReminders(this) }
    internal val timer by lazy { TimerRepository(database, settings, reminders) }
}
