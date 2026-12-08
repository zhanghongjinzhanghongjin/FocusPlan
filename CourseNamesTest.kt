package app.focusplan.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class CourseNamesTest {
    @Test fun normalizesWidthCaseAndWhitespace() {
        assertEquals("cs 101", normalizedCourseText("　ＣＳ\t  101　"))
        assertEquals("2026 秋", normalizedCourseText("２０２６\u00a0秋"))
    }

    @Test fun blankInputsHaveEmptyKeys() {
        assertEquals("", normalizedCourseText("　\t "))
    }
}
