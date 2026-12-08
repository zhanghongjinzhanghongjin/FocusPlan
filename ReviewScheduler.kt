package app.focusplan.domain

data class ReviewLoad(val day: Long, val minutes: Int)
data class ReviewChapter(val key: Long, val title: String, val minutes: Int, val lockedDay: Long? = null)
data class ScheduledChapter(val chapter: ReviewChapter, val day: Long)
data class ReviewDay(val day: Long, val occupied: Long, val chapters: List<ScheduledChapter>, val remaining: Long)
enum class ReviewIssue { BEFORE_EXAM, CHAPTER_TOO_LONG, INSUFFICIENT_CAPACITY, LOCKED_CAPACITY }
data class UnscheduledChapter(val chapter: ReviewChapter, val issue: ReviewIssue)
data class ReviewSchedule(val days: List<ReviewDay>, val unscheduled: List<UnscheduledChapter>) {
    val canApply get() = unscheduled.isEmpty() && days.none { it.remaining < 0 }
}

fun scheduleReview(startDay: Long, examDay: Long, dailyMinutes: Int,
                   load: List<ReviewLoad>, chapters: List<ReviewChapter>): ReviewSchedule {
    require(dailyMinutes in 1..1440 && startDay < examDay)
    require(chapters.map { it.key }.toSet().size == chapters.size && chapters.all { it.minutes in 1..1440 })
    val occupied = load.filter { it.day in startDay until examDay }
        .groupingBy { it.day }.fold(0L) { sum, item -> sum + item.minutes }
    val usage = occupied.toMutableMap()
    val scheduled = mutableListOf<ScheduledChapter>()
    val missing = mutableListOf<UnscheduledChapter>()
    fun assign(chapter: ReviewChapter, day: Long) {
        usage[day] = usage.getOrDefault(day, 0) + chapter.minutes
        scheduled += ScheduledChapter(chapter, day)
    }
    for (chapter in chapters.filter { it.lockedDay != null }) {
        val day = requireNotNull(chapter.lockedDay)
        if (day !in startDay until examDay) {
            missing += UnscheduledChapter(chapter, ReviewIssue.BEFORE_EXAM)
        } else {
            assign(chapter, day)
            if (usage.getValue(day) > dailyMinutes) missing += UnscheduledChapter(chapter, ReviewIssue.LOCKED_CAPACITY)
        }
    }
    for (chapter in chapters.filter { it.lockedDay == null }) {
        if (chapter.minutes > dailyMinutes) {
            missing += UnscheduledChapter(chapter, ReviewIssue.CHAPTER_TOO_LONG)
            continue
        }
        var day = startDay
        while (day < examDay && dailyMinutes - usage.getOrDefault(day, 0) < chapter.minutes) day++
        if (day == examDay) missing += UnscheduledChapter(chapter, ReviewIssue.INSUFFICIENT_CAPACITY)
        else assign(chapter, day)
    }
    val byDay = scheduled.groupBy { it.day }
    return ReviewSchedule(usage.keys.sorted().map { day ->
        ReviewDay(day, occupied.getOrDefault(day, 0), byDay[day].orEmpty(), dailyMinutes - usage.getValue(day))
    }, missing)
}
