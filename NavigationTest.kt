package app.focusplan

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.focusplan.data.*
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun everyTabReachesCountdownAndSelectionSurvivesRapidTapsAndRecreation() {
        val routes = listOf("today", "tasks", "focus", "calendar", "events")
        waitForTabs()
        for (route in routes.dropLast(1)) {
            select(route)
            select("events")
            compose.onNodeWithContentDescription("新增倒数日").assertIsDisplayed()
        }
        select("tasks")
        compose.onNodeWithTag("bottom-tabs").performTouchInput {
            for (index in routes.indices) click(Offset(width * (index + 0.5f) / routes.size, height * 0.35f))
        }
        assertTab("events")
        select("events")
        select("events")
        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        assertTab("events")
        scenario.recreate()
        waitForTabs()
        assertTab("events")
        select("tasks")
    }

    @Test fun hiddenChapterOpensWithoutClearingTaskFilters() {
        val app = compose.activity.application as FocusPlanApp
        val dao = app.database.planner()
        val today = LocalDate.now().toEpochDay()
        val title = "章节 ${System.nanoTime()}"
        val examTitle = "考试-$title"
        val courseName = "课程-$title"
        val tagName = "标签-$title"
        val fixture = runBlocking {
            app.planner.saveCourse(null, courseName, "测试", "", "", CourseColor.MINT)
            val course = app.planner.courses.first().single { it.name == courseName }
            val tag = dao.saveTag(TagEntity(name = tagName))
            val plan = dao.insertExamPlan(ExamPlanEntity(countdownId = null, courseId = null, title = examTitle,
                examDay = today + 30, reviewStartDay = today - 25, dailyMinutes = 60))
            val task = dao.saveTask(TaskEntity(title = title, plannedDay = today - 20, examPlanId = plan))
            val current = dao.saveTask(TaskEntity(title = "本日-$title", plannedDay = today, examPlanId = plan, tagId = tag))
            FilterFixture(task, current, plan, tag, course.id)
        }
        try {
            waitForTabs()
            select("tasks")
            chooseFilter("全部标签", tagName)
            chooseFilter("全部课程", "$courseName（测试）")
            chooseFilter("全部状态", "待完成")
            compose.onNodeWithTag("task-list").performScrollToNode(hasText("查看未关联课程的任务"))
            compose.onNodeWithText("查看未关联课程的任务").performClick()
            compose.onNodeWithText("本日-$title").assertExists()
            chooseFilter("未关联课程", "$courseName（测试）")
            compose.onNodeWithText("本周").performScrollTo().performClick()
            select("events")
            compose.onNodeWithText("考试冲刺").performClick()
            compose.onNode(hasScrollAction()).performScrollToNode(hasText(examTitle))
            compose.onNodeWithText(examTitle).performClick()
            compose.onNode(hasScrollAction()).performScrollToNode(hasText(title))
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithText("关闭").assertIsDisplayed().performClick()
            assertTab("tasks")
            compose.onNodeWithText("本周").assertIsSelected()
            compose.onNodeWithText(tagName).assertExists()
            compose.onNodeWithText("$courseName（测试）").assertExists()
            compose.onNodeWithText("待完成").assertExists()
            compose.onNodeWithText(title).assertDoesNotExist()
            select("events")
            select("tasks")
            compose.onNodeWithText("本周").assertIsSelected()
            compose.onNodeWithText("$courseName（测试）").assertExists()
        } finally {
            runBlocking {
                for (taskId in listOf(fixture.chapter, fixture.current)) {
                    app.planner.deleteTask(taskId)
                    app.planner.purgeTask(taskId)
                }
                dao.deleteTag(fixture.tag)
                val sql = app.database.openHelper.writableDatabase
                sql.execSQL("DELETE FROM exam_plans WHERE id=?", arrayOf(fixture.plan))
                sql.execSQL("DELETE FROM courses WHERE id=?", arrayOf(fixture.course))
            }
        }
    }

    private data class FilterFixture(val chapter: Long, val current: Long, val plan: Long, val tag: Long, val course: Long)

    private fun chooseFilter(label: String, option: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.onNodeWithText(option).performClick()
    }

    private fun waitForTabs() {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("tab-today").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun select(route: String) {
        compose.onNodeWithTag("tab-$route").performClick()
        assertTab(route)
    }

    private fun assertTab(route: String) {
        compose.onNodeWithTag("destination-$route").assertIsDisplayed()
        for (name in listOf("today", "tasks", "focus", "calendar", "events")) {
            val target = compose.onNodeWithTag("tab-$name")
            if (name == route) target.assertIsSelected() else target.assertIsNotSelected()
        }
    }

    @Test fun opensEveryDestinationAndAddsTaskFromDashboard() {
        val name = "导航测试 ${System.nanoTime()}"
        compose.waitUntil(10_000) { compose.onAllNodesWithText("添加任务").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("添加任务").performClick()
        compose.onNodeWithText("任务名称").performTextInput(name)
        compose.onNodeWithText("保存", substring = false).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(name).performClick()
        compose.onNodeWithText("删除任务").performClick()
        compose.onNodeWithText("删除", substring = false).performClick()
        compose.onNodeWithText("专注", substring = false).performClick()
        compose.onNodeWithText("开始专注").assertIsDisplayed()
        compose.onNodeWithText("日历").performClick()
        compose.onNodeWithContentDescription("上个月").performClick()
        compose.onNodeWithContentDescription("下个月").performClick()
        compose.onNodeWithText("今天").performClick()
        compose.onNodeWithText("倒数日", substring = false).performClick()
        compose.onNodeWithContentDescription("新增倒数日").assertIsDisplayed()
        compose.onNodeWithContentDescription("打开设置").performClick()
        compose.onNodeWithText("外观").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("今日", substring = false).performClick()
        compose.onNodeWithContentDescription("学习统计").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("近七天专注"))
        compose.onNodeWithText("近七天专注").assertIsDisplayed()
    }
}
