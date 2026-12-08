package app.focusplan.domain

import java.time.LocalDate

enum class TeachingRepeat { EVERY, ODD, EVEN }
enum class ExceptionKind { CANCEL, MOVE }

data class TeachingTerm(val id: Long, val firstDay: Long, val lastDay: Long)
data class ClassRule(
    val id: Long, val termId: Long, val courseId: Long, val weekday: Int,
    val startMinute: Int, val endMinute: Int, val location: String,
    val firstWeek: Int, val lastWeek: Int, val repeat: TeachingRepeat
)
data class ClassException(
    val ruleId: Long, val originalDay: Long, val kind: ExceptionKind,
    val targetDay: Long? = null, val targetStartMinute: Int? = null,
    val targetEndMinute: Int? = null, val targetLocation: String? = null
)
data class ClassOccurrence(
    val ruleId: Long, val courseId: Long, val termId: Long, val originalDay: Long, val day: Long,
    val startMinute: Int, val endMinute: Int, val location: String, val moved: Boolean
)

fun teachingWeek(term: TeachingTerm, day: Long): Int? =
    if (day !in term.firstDay..term.lastDay) null
    else ((day - weekDays(term.firstDay).first()) / 7 + 1).toInt()

fun ClassRule.occursOn(term: TeachingTerm, day: Long): Boolean {
    val week = teachingWeek(term, day) ?: return false
    return week in firstWeek..lastWeek && LocalDate.ofEpochDay(day).dayOfWeek.value == weekday &&
        (repeat == TeachingRepeat.EVERY || (week % 2 == 1) == (repeat == TeachingRepeat.ODD))
}

fun validClassTime(start: Int, end: Int): Boolean = start in 0..1439 && end in 1..1440 && start < end

fun ClassException.isValidFor(rule: ClassRule, term: TeachingTerm): Boolean {
    if (ruleId != rule.id || !rule.occursOn(term, originalDay)) return false
    return when (kind) {
        ExceptionKind.CANCEL -> targetDay == null && targetStartMinute == null && targetEndMinute == null && targetLocation == null
        ExceptionKind.MOVE -> targetDay != null && targetDay in term.firstDay..term.lastDay &&
            targetStartMinute != null && targetEndMinute != null && validClassTime(targetStartMinute, targetEndMinute)
    }
}

fun expandClasses(
    terms: List<TeachingTerm>, rules: List<ClassRule>, exceptions: List<ClassException>, firstDay: Long, lastDay: Long
): List<ClassOccurrence> {
    val termById = terms.associateBy { it.id }
    val rulesById = rules.associateBy { it.id }
    val replacements = exceptions.associateBy { it.ruleId to it.originalDay }
    val classes = buildList {
        for (rule in rules) {
            val term = termById[rule.termId] ?: continue
            val first = maxOf(firstDay, term.firstDay, weekDays(term.firstDay).first() + (rule.firstWeek - 1L) * 7)
            val last = minOf(lastDay, term.lastDay, weekDays(term.firstDay).first() + rule.lastWeek * 7L - 1)
            if (first > last) continue
            var day = first + Math.floorMod(rule.weekday - LocalDate.ofEpochDay(first).dayOfWeek.value, 7)
            while (day <= last) {
                if (rule.occursOn(term, day) && (rule.id to day) !in replacements) {
                    add(ClassOccurrence(rule.id, rule.courseId, rule.termId, day, day, rule.startMinute,
                        rule.endMinute, rule.location, moved = false))
                }
                day += 7
            }
        }
        for (change in exceptions) {
            val day = change.targetDay ?: continue
            if (change.kind != ExceptionKind.MOVE || day !in firstDay..lastDay) continue
            val rule = rulesById[change.ruleId] ?: continue
            add(ClassOccurrence(rule.id, rule.courseId, rule.termId, change.originalDay, day,
                requireNotNull(change.targetStartMinute), requireNotNull(change.targetEndMinute),
                change.targetLocation ?: rule.location, moved = true))
        }
    }
    return classes.sortedWith(compareBy(ClassOccurrence::day, ClassOccurrence::startMinute, ClassOccurrence::ruleId))
}

fun firstClassConflict(classes: List<ClassOccurrence>): Pair<ClassOccurrence, ClassOccurrence>? =
    classes.sortedWith(compareBy(ClassOccurrence::day, ClassOccurrence::startMinute))
        .zipWithNext().firstOrNull { (a, b) -> a.day == b.day && a.endMinute > b.startMinute }
