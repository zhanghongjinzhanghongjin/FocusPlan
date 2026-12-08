package app.focusplan

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusplan.data.SettingsRepository
import app.focusplan.data.ThemeMode
import app.focusplan.data.UserSettings
import app.focusplan.data.Accent
import app.focusplan.data.ReminderTone
import app.focusplan.domain.TimerConfig
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun persistsProfileAndPreferencesAcrossStoreReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "profile-${System.nanoTime()}.preferences_pb")
        suspend fun reopen(check: suspend (SettingsRepository) -> Unit) {
            val job = SupervisorJob()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
            try {
                check(SettingsRepository(store))
            } finally {
                job.cancelAndJoin()
            }
        }
        val expected = UserSettings(ThemeMode.DARK, TimerConfig(45, 8, 20, 3), false, "晨读", "sun", false,
            Accent.LAVENDER, false, ReminderTone.ALARM)
        try {
            reopen { repo ->
                assertEquals(UserSettings(), repo.settings.first())
                repo.setProfile(" 晨读 ", "sun")
                repo.setTheme(ThemeMode.DARK)
                repo.setTimer(expected.timer)
                repo.setVibrate(false)
                repo.setNotificationsEnabled(false)
                assertEquals(false, repo.claimNotificationExplanation())
                repo.setAccent(expected.accent)
                repo.setSound(false)
                repo.setReminderTone(expected.reminderTone)
            }
            reopen { repo ->
                assertEquals(expected, repo.settings.first())
                repo.replace(UserSettings(theme = ThemeMode.LIGHT))
            }
            reopen {
                assertEquals(UserSettings(theme = ThemeMode.LIGHT), it.settings.first())
                assertEquals(true, it.claimNotificationExplanation())
            }
            reopen {
                it.replace(UserSettings())
                assertEquals(false, it.claimNotificationExplanation())
            }
        } finally {
            file.delete()
        }
        Unit
    }

    @Suppress("DEPRECATION")
    @Test fun showsInstalledVersionAndBuildInProfile() {
        val app = compose.activity
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        val version = "版本 ${info.versionName} · Build ${info.versionCode}"
        compose.onNodeWithContentDescription("个人中心").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(version))
        compose.onNodeWithText(version).assertIsDisplayed()
    }

    @Test fun editsProfileAndChangesThemeFromPersonalCenter() {
        val repo = (compose.activity.application as FocusPlanApp).settings
        val original = runBlocking { repo.settings.first() }
        val theme = if (original.theme == ThemeMode.DARK) ThemeMode.LIGHT else ThemeMode.DARK
        val themeText = mapOf(ThemeMode.DARK to "深色", ThemeMode.LIGHT to "浅色", ThemeMode.SYSTEM to "跟随系统")
        try {
            compose.onNodeWithContentDescription("个人中心").performClick()
            compose.onNodeWithContentDescription("编辑个人资料").performClick()
            compose.onNodeWithText("昵称").performTextReplacement("晨间自习")
            compose.onNodeWithText("弯月").performClick()
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("晨间自习").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("设置").performClick()
            compose.onNodeWithText(themeText.getValue(original.theme)).performClick()
            compose.onNodeWithText(themeText.getValue(theme)).performClick()
            runBlocking {
                withTimeout(5000) {
                    repo.settings.first { it.nickname == "晨间自习" && it.avatar == "moon" && it.theme == theme }
                }
            }
            compose.onNodeWithText(themeText.getValue(theme)).assertIsDisplayed()
        } finally {
            runBlocking { repo.replace(original) }
        }
    }
}
