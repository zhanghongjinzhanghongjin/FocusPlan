package app.focusplan

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.focusplan.data.Accent
import app.focusplan.data.ThemeMode
import app.focusplan.ui.accentScheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GlobalThemeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun screensUseSelectedPaletteInBothModes() {
        val settings = (compose.activity.application as FocusPlanApp).settings
        val saved = runBlocking { settings.settings.first() }
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        fun select(label: String) = compose.onNode(tab and hasText(label)).performClick()
        fun back() = compose.onNodeWithContentDescription("返回").performClick()
        try {
            compose.waitUntil(10_000) { compose.onAllNodes(tab).fetchSemanticsNodes().size == 5 }
            for (dark in listOf(false, true)) for (accent in Accent.entries) {
                runBlocking { settings.replace(saved.copy(accent = accent, theme = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) }
                val scheme = accentScheme(accent, dark)
                for (page in listOf("任务", "专注", "日历", "倒数日", "今日")) {
                    select(page)
                    assertPageColors(scheme, "$accent dark=$dark $page")
                }
                compose.onNodeWithContentDescription("学习统计").performClick()
                assertPageColors(scheme, "统计 $accent")
                back()
                compose.onNodeWithContentDescription("个人中心").performClick()
                assertPageColors(scheme, "个人中心 $accent")
                compose.onNodeWithContentDescription("编辑个人资料").performClick()
                val dialog = compose.onNode(isDialog()).captureToImage().toPixelMap()
                var dialogSurface = 0
                for (y in 4 until dialog.height step 12) for (x in 4 until dialog.width step 12) {
                    if (dialog[x, y].toArgb() == scheme.surfaceContainerHigh.toArgb()) dialogSurface++
                }
                assertTrue("$accent dialog surface", dialogSurface > 10)
                compose.onNodeWithText("取消").performClick()
                back()
            }
        } finally {
            runBlocking { settings.replace(saved) }
        }
    }

    private fun assertPageColors(scheme: ColorScheme, screen: String) {
        compose.waitForIdle()
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val surfaces = setOf(scheme.surfaceContainerLowest, scheme.surfaceContainerLow, scheme.surfaceContainer,
            scheme.surfaceContainerHigh, scheme.surfaceContainerHighest, scheme.primaryContainer, scheme.secondaryContainer)
            .map { it.toArgb() }.toSet()
        var background = 0
        var containers = 0
        for (y in 4 until pixels.height step 12) for (x in 4 until pixels.width step 12) {
            val color = pixels[x, y].toArgb()
            if (color == scheme.background.toArgb()) background++
            if (color in surfaces) containers++
        }
        assertTrue("$screen background", background > 10)
        assertTrue("$screen cards or navigation", containers > 10)
    }
}
