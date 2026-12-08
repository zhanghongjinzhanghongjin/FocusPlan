package app.focusplan.domain

import java.text.Normalizer
import java.util.Locale

fun normalizedCourseText(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC)
        .trim()
        .replace(Regex("[\\p{Z}\\s]+"), " ")
        .lowercase(Locale.ROOT)
