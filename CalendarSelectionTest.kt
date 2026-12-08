package app.focusplan

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.focusplan.data.TaskEntity
import app.focusplan.data.Accent
import app.focusplan.data.ThemeMode
import app.focusplan.ui.FocusPlanTheme
import app.focusplan.ui.CalendarContent
import app.focusplan.ui.PlannerState
import app.focusplan.ui.dateText
import java.time.LocalDate
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarSelectionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectionMovesOutlineTitleAndRecordsAcrossMonthBoundaries() {
        val today = LocalDate.of(2026, 11, 30)
        val dates = listOf(today.withDayOfMonth(1), today.minusDays(7), today, today.plusDays(1))
        val tasks = dates.mapIndexed { index, date ->
            TaskEntity(id = index + 1L, title = "任务 $date", plannedDay = date.toEpochDay())
        }
        var outline = Color.Transparent
        compose.setContent {
            FocusPlanTheme(ThemeMode.LIGHT, false, Accent.BLOSSOM) {
                outline = MaterialTheme.colorScheme.primary
                CalendarContent(PlannerState(allTasks = tasks, today = today.toEpochDay()))
            }
        }
        val list = compose.onNode(hasScrollAction())
        fun cell(date: LocalDate) = compose.onNodeWithContentDescription(dateText(date.toEpochDay()), substring = true)
        for (date in dates) {
            list.performScrollToIndex(0)
            cell(date).performClick().assertIsSelected()
            val pixels = cell(date).captureToImage().toPixelMap()
            // A full-opacity stroke at the middle of the left edge belongs only to the selected cell.
            assertEquals(outline.toArgb(), pixels[0, pixels.height / 2].toArgb())
            if (date != today) {
                cell(today).assertIsNotSelected()
                val todayPixels = cell(today).captureToImage().toPixelMap()
                assertNotEquals(outline.toArgb(), todayPixels[0, todayPixels.height / 2].toArgb())
            }
            compose.onAllNodesWithText(dateText(date.toEpochDay())).onFirst().assertIsDisplayed()
            list.performScrollToNode(hasText("任务 $date"))
            compose.onNodeWithText("任务 $date").assertIsDisplayed()
        }
        list.performScrollToIndex(0)
        compose.onNodeWithContentDescription("上个月").performClick()
        cell(today.withDayOfMonth(1)).assertIsSelected()
        cell(today.minusDays(7)).performClick().assertIsSelected()
    }

}
