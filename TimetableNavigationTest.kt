package app.focusplan

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.focusplan.domain.weekDays
import app.focusplan.ui.dateText
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimetableNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun opensFromCoursesAndSwitchesWeeksAndReturns() {
        val monday = weekDays(LocalDate.now().toEpochDay()).first()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("tab-tasks").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tab-tasks").performClick()
        compose.onNodeWithText("课程").performClick()
        compose.onNodeWithText("课程表").performClick()
        compose.onNodeWithTag("timetable-week").assertIsDisplayed()
        assertWeek(monday)
        compose.onNodeWithText("上一周").performClick()
        assertWeek(monday - 7)
        compose.onNodeWithText("下一周").performClick()
        compose.onNodeWithText("下一周").performClick()
        assertWeek(monday + 7)
        compose.onNodeWithText("本周").performClick()
        assertWeek(monday)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("学期管理").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("学期管理").performClick()
        compose.onNodeWithText("新建学期").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("课程管理").assertIsDisplayed()
    }

    private fun assertWeek(monday: Long) {
        compose.onNodeWithText(dateText(monday), substring = true).assertIsDisplayed()
    }
}
