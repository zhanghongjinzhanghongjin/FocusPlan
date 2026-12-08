package app.focusplan.domain

data class StudySlot(val weekday: Int, val start: Int, val end: Int) {
    init {
        require(weekday in 1..7 && validClassTime(start, end)) { "请选择有效星期，结束时间必须晚于开始时间。" }
    }
}

data class StudyHours(val slots: List<StudySlot>) {
    init {
        for (day in slots.groupBy { it.weekday }.values) {
            require(day.sortedBy { it.start }.zipWithNext().none { (a, b) -> a.end > b.start }) { "同一天的学习时段重叠。" }
        }
    }

    fun addToDays(days: Set<Int>, start: Int, end: Int): StudyHours {
        require(days.isNotEmpty()) { "请选择星期。" }
        return StudyHours((slots + days.map { StudySlot(it, start, end) }).distinct())
    }

    fun restDays(days: Set<Int>) = StudyHours(slots.filterNot { it.weekday in days })

    fun encode() = slots.sortedWith(compareBy(StudySlot::weekday, StudySlot::start))
        .joinToString(";") { listOf(it.weekday, it.start, it.end).joinToString(",") }

    companion object {
        fun decode(value: String): StudyHours = StudyHours(if (value.isEmpty()) emptyList() else value.split(';').map { item ->
            val fields = item.split(',')
            require(fields.size == 3)
            StudySlot(fields[0].toInt(), fields[1].toInt(), fields[2].toInt())
        })
    }
}
