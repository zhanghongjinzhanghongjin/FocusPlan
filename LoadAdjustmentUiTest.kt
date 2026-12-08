package app.focusplan

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.focusplan.data.Accent
import app.focusplan.data.ThemeMode
import app.focusplan.domain.*
import app.focusplan.ui.AdjustmentPanel
import app.focusplan.ui.FocusPlanTheme
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoadAdjustmentUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun lightNarrowCancelAndConfirm() = exercise(false)
    @Test fun darkNarrowCancelAndConfirm() = exercise(true)

    private fun exercise(dark: Boolean) {
        val now = ZonedDateTime.now()
        val day = now.toLocalDate().toEpochDay()
        val task = WorkItem(1, "控制器", day, null, 60)
        val start = now.plusDays(1).toLocalDate().atStartOfDay(now.zone).toInstant()
        val capacity = mapOf(day+1 to listOf(AvailableInterval(start,start.plusSeconds(7200))))
        val load = analyzeWorkload(listOf(task),capacity,now,7)
        var writes = 0
        compose.setContent {
            FocusPlanTheme(ThemeMode.SYSTEM,dark,Accent.LAVENDER) {
                Box(Modifier.width(300.dp)) {
                    AdjustmentPanel(load, { move, done ->
                        assertEquals(day+1,move.target)
                        writes++
                        done("计划日期已更新")
                    }, {}, {})
                }
            }
        }
        fun preview() {
            compose.onNodeWithText("查看改期建议").performClick()
            compose.onNodeWithText("原计划",substring=true).assertIsDisplayed()
            compose.onNodeWithText("应用建议…").performClick()
            compose.onNodeWithText("新计划",substring=true).assertIsDisplayed()
        }
        preview()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertEquals(0,writes) }
        preview()
        compose.onNodeWithText("确认保存").performClick()
        compose.onNodeWithText("计划日期已更新").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1,writes) }
    }
}
