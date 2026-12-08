package app.focusplan

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DashboardClockTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun visibleHeaderTicksUsingDeviceTime() {
        val format = DateTimeFormatter.ofPattern("HH:mm:ss")
        val clock = Regex("[0-9]{2}:[0-9]{2}:[0-9]{2}")
        val node = compose.onAllNodes(SemanticsMatcher("time with seconds") {
            SemanticsProperties.Text in it.config &&
                it.config[SemanticsProperties.Text].any { text -> clock.matches(text.text) }
        })
        fun clockText() = node.fetchSemanticsNodes().firstOrNull()?.config
            ?.get(SemanticsProperties.Text)?.firstOrNull()?.text
        compose.waitUntil(10_000) { clockText() != null }
        val initial = clockText()
        compose.waitUntil(5_000) {
            val shown = clockText()
            val now = LocalTime.now()
            shown != initial && shown in setOf(now.format(format), now.minusSeconds(1).format(format))
        }
    }
}
