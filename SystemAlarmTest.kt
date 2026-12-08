package app.focusplan

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.TaskEntity
import app.focusplan.domain.Phase
import app.focusplan.domain.TimerAction
import app.focusplan.domain.TimerMode
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.*
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the real system clock, installed receiver and production Room database on a test device. */
@RunWith(AndroidJUnit4::class)
class SystemAlarmTest {
    @Test fun homeReceivesOneMinuteCompletion() = runMinute(screenOff = false)
    @Test fun sleepingDeviceReceivesOneMinuteCompletion() = runMinute(screenOff = true)

    private fun runMinute(screenOff: Boolean): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as FocusPlanApp
        val notifications = app.getSystemService(NotificationManager::class.java)
        val automation = instrumentation.uiAutomation
        fun key(key: String) {
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("input keyevent $key")).use { it.readBytes() }
        }
        if (Build.VERSION.SDK_INT >= 33) automation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        assumeTrue("Grant exact-alarm access on the test device", app.reminders.access().exact)
        assumeTrue(app.reminders.access().notifications)
        assumeTrue(app.timer.state.first().phase == Phase.IDLE)
        if (screenOff) assumeFalse(app.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        val preferences = app.settings.settings.first()
        val name = "后台计时验证 ${System.nanoTime()}"
        val dao = app.database.planner()
        val id = dao.saveTask(TaskEntity(title = name, plannedDay = LocalDate.now().toEpochDay()))
        try {
            app.settings.replace(preferences.copy(notificationsEnabled = true, soundEnabled = true, vibrate = true))
            app.timer.dispatch(TimerAction.Start(id, TimerMode.SINGLE, 60_000))
            key(if (screenOff) "KEYCODE_SLEEP" else "KEYCODE_HOME")
            // No Sync or foreground Activity: only the system alarm can settle this one-minute timer.
            val records = withTimeout(100_000L) {
                app.planner.sessions.first { rows -> rows.any { it.taskId == id } }.filter { it.taskId == id }
            }
            assertEquals(60_000L, records.single().durationMs)
            assertTrue(records.single().completed)
            val posted = withTimeout(10_000L) {
                var actual = notifications.activeNotifications.firstOrNull { it.notification.extras.getCharSequence("android.text").toString().contains(name) }
                while (actual == null) {
                    delay(100)
                    actual = notifications.activeNotifications.firstOrNull { it.notification.extras.getCharSequence("android.text").toString().contains(name) }
                }
                actual
            }
            val channel = notifications.getNotificationChannel(posted.notification.channelId)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
            assertTrue(channel.shouldVibrate())
            assertNotNull(channel.sound)
            notifications.cancel(posted.tag, posted.id)
        } finally {
            if (screenOff) key("KEYCODE_WAKEUP")
            if (app.timer.state.first().taskId == id) app.timer.dispatch(TimerAction.End)
            app.database.openHelper.writableDatabase.execSQL("DELETE FROM focus_sessions WHERE taskId=?", arrayOf(id))
            dao.moveToTrash(id, System.currentTimeMillis())
            dao.purgeTrash(id)
            app.settings.replace(preferences)
        }
    }
}
