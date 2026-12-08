package app.focusplan

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.UserSettings
import app.focusplan.domain.Phase
import app.focusplan.reminder.PhaseCompletion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompletionReminderTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val completion = PhaseCompletion(Phase.FOCUS, 25 * 60_000, "复习课文")
    private val muted = UserSettings(soundEnabled = false, vibrate = false)

    @Test fun foregroundCompletionCanBeDismissedOrOpenRecordsEvenWithNotificationsOff() {
        val reminders = (compose.activity.application as FocusPlanApp).reminders
        fun complete() = runBlocking { reminders.phaseFinished(completion, muted.copy(notificationsEnabled = false)) }
        complete()
        compose.onNodeWithText(completion.message).assertIsDisplayed()
        compose.onNodeWithText("知道了").performClick()
        assertNull(reminders.dialog.value)
        complete()
        compose.onNodeWithText("查看学习记录").performClick()
        compose.onNodeWithText("专注记录").assertIsDisplayed()
        assertNull(reminders.dialog.value)
    }

    @Test fun backgroundCompletionPostsSilentHighImportanceNotificationAndOpensRecords() {
        val app = compose.activity.application as FocusPlanApp
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        try {
            runBlocking { app.reminders.phaseFinished(completion, muted) }
            assertNull(app.reminders.dialog.value)
            val notification = manager.activeNotifications.single { it.id == 10 }.notification
            val channel = manager.getNotificationChannel(notification.channelId)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
            assertNull(channel.sound)
            assertFalse(channel.shouldVibrate())
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            notification.contentIntent.send()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("专注记录").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("专注记录").assertIsDisplayed()
        } finally {
            manager.cancel(10)
        }
    }

    @Test fun testNotificationUsesTheDiagnosedChannelAndRespectsTheAppSwitch() {
        val app = compose.activity.application as FocusPlanApp
        val manager = app.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val info = app.reminders.diagnostics(muted)
        assertFalse(info.sound)
        assertFalse(info.vibrate)
        assertFalse(app.reminders.testNotification(muted.copy(notificationsEnabled = false)))
        try {
            assertTrue(app.reminders.testNotification(muted))
            compose.waitUntil(5_000) { manager.activeNotifications.any { it.id == 12 } }
            val notification = manager.activeNotifications.single { it.id == 12 }.notification
            assertEquals(info.id, notification.channelId)
            assertEquals("专注提醒测试", notification.extras.getString("android.title"))
        } finally {
            manager.cancel(12)
        }
    }
}
