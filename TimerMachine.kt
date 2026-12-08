package app.focusplan.domain

private const val MINUTE_MS = 60_000L

enum class Phase { IDLE, FOCUS, SHORT_BREAK, LONG_BREAK }
enum class TimerMode { CYCLE, SINGLE, STOPWATCH }
data class CourseAttribution(val id: Long?, val title: String?)

fun singleDurationMs(hours: Int, minutes: Int): Long? {
    if (hours !in 0..99 || minutes !in 0..59) return null
    return ((hours * 60 + minutes) * MINUTE_MS).takeIf { it > 0 }
}

data class TimerConfig(
    val focusMinutes: Int = 25,
    val shortMinutes: Int = 5,
    val longMinutes: Int = 15,
    val longInterval: Int = 4
) {
    init {
        require(focusMinutes in 1..180 && shortMinutes in 1..60 && longMinutes in 1..120 && longInterval in 1..12)
    }

    fun duration(phase: Phase): Long = MINUTE_MS * when (phase) {
        Phase.IDLE -> 0
        Phase.FOCUS -> focusMinutes
        Phase.SHORT_BREAK -> shortMinutes
        Phase.LONG_BREAK -> longMinutes
    }
}

data class TimerSnapshot(
    val phase: Phase = Phase.IDLE,
    val startedAt: Long? = null,
    val endsAt: Long? = null,
    val pausedRemainingMs: Long? = null,
    val durationMs: Long = 0,
    val rounds: Int = 0,
    val taskId: Long? = null,
    val mode: TimerMode = TimerMode.CYCLE,
    val elapsedMs: Long = 0,
    val runningSince: Long? = null,
    val course: CourseAttribution? = null
) {
    val paused get() = if (mode == TimerMode.STOPWATCH) phase == Phase.FOCUS && runningSince == null else pausedRemainingMs != null

    fun elapsed(now: Long): Long = if (mode == TimerMode.STOPWATCH) {
        elapsedMs + (runningSince?.let { (now - it).coerceAtLeast(0) } ?: 0)
    } else durationMs - remaining(now)

    fun remaining(now: Long): Long =
        pausedRemainingMs ?: (endsAt?.minus(now) ?: 0).coerceIn(0, durationMs)
}

sealed interface TimerAction {
    data class Start(val taskId: Long?, val mode: TimerMode = TimerMode.CYCLE, val singleMs: Long? = null,
                     val course: CourseAttribution? = null) : TimerAction
    data object Sync : TimerAction
    data object Pause : TimerAction
    data object Resume : TimerAction
    data object End : TimerAction
    data object Discard : TimerAction
    data object Skip : TimerAction
    data object Reset : TimerAction
}

data class RecordedFocus(
    val startedAt: Long,
    val endedAt: Long,
    val durationMs: Long,
    val completed: Boolean,
    val taskId: Long?,
    val mode: TimerMode = TimerMode.CYCLE,
    val course: CourseAttribution? = null
)

data class TimerTransition(
    val state: TimerSnapshot,
    val record: RecordedFocus? = null,
    val finishedPhase: Phase? = null
)

object TimerMachine {
    fun step(
        previous: TimerSnapshot,
        action: TimerAction,
        now: Long,
        config: TimerConfig,
        expected: TimerSnapshot? = null
    ): TimerTransition {
        val synced = advance(previous, now, config)
        // A button rendered for an expired phase must never mutate the following phase.
        if (synced.finishedPhase != null || (expected != null && expected != previous)) return synced
        val state = synced.state
        return when (action) {
            is TimerAction.Start -> if (state.phase == Phase.IDLE) {
                val focus = when (action.mode) {
                    TimerMode.CYCLE -> running(Phase.FOCUS, now, state.rounds, config, action.taskId)
                    TimerMode.STOPWATCH -> TimerSnapshot(Phase.FOCUS, startedAt = now, rounds = state.rounds,
                        taskId = action.taskId, mode = action.mode, runningSince = now)
                    TimerMode.SINGLE -> {
                        val duration = action.singleMs?.takeIf { it in MINUTE_MS..(5999 * MINUTE_MS) } ?: return synced
                        TimerSnapshot(Phase.FOCUS, now, now + duration, durationMs = duration,
                            rounds = state.rounds, taskId = action.taskId, mode = action.mode)
                    }
                }
                TimerTransition(focus.copy(course = action.course))
            } else synced
            TimerAction.Pause -> if (state.runningSince != null) {
                TimerTransition(state.copy(elapsedMs = state.elapsed(now), runningSince = null))
            } else if (state.endsAt != null) {
                TimerTransition(state.copy(pausedRemainingMs = state.remaining(now), endsAt = null))
            } else synced
            TimerAction.Resume -> if (state.mode == TimerMode.STOPWATCH && state.paused) {
                TimerTransition(state.copy(runningSince = now))
            } else if (state.pausedRemainingMs != null) {
                TimerTransition(state.copy(endsAt = now + state.pausedRemainingMs, pausedRemainingMs = null))
            } else synced
            TimerAction.End -> if (state.phase == Phase.FOCUS) {
                val elapsed = state.elapsed(now)
                TimerTransition(
                    TimerSnapshot(rounds = state.rounds),
                    if (elapsed > 0) record(state, now, elapsed, state.mode == TimerMode.STOPWATCH) else null
                )
            } else if (state.phase != Phase.IDLE) TimerTransition(afterBreak(state)) else synced
            TimerAction.Discard -> if (state.mode == TimerMode.STOPWATCH && state.phase == Phase.FOCUS) {
                TimerTransition(TimerSnapshot(rounds = state.rounds))
            } else synced
            TimerAction.Skip -> if (state.phase == Phase.SHORT_BREAK || state.phase == Phase.LONG_BREAK) {
                TimerTransition(afterBreak(state))
            } else synced
            TimerAction.Reset -> if (state.phase == Phase.IDLE) TimerTransition(TimerSnapshot()) else synced
            TimerAction.Sync -> synced
        }
    }

    private fun advance(state: TimerSnapshot, now: Long, config: TimerConfig): TimerTransition {
        val end = state.endsAt ?: return TimerTransition(state)
        if (now < end) return TimerTransition(state)
        if (state.phase != Phase.FOCUS) return TimerTransition(afterBreak(state), finishedPhase = state.phase)
        val session = record(state, end, state.durationMs, true)
        if (state.mode == TimerMode.SINGLE) return TimerTransition(TimerSnapshot(rounds = state.rounds), session, Phase.FOCUS)
        val rounds = state.rounds + 1
        val breakPhase = if (rounds >= config.longInterval) Phase.LONG_BREAK else Phase.SHORT_BREAK
        val rest = running(breakPhase, end, rounds, config, null)
        return if (now >= requireNotNull(rest.endsAt)) {
            TimerTransition(afterBreak(rest), session, breakPhase)
        } else {
            TimerTransition(rest, session, Phase.FOCUS)
        }
    }

    private fun running(phase: Phase, now: Long, rounds: Int, config: TimerConfig, taskId: Long?): TimerSnapshot {
        val duration = config.duration(phase)
        return TimerSnapshot(phase, now, now + duration, null, duration, rounds, taskId)
    }

    private fun afterBreak(state: TimerSnapshot): TimerSnapshot =
        TimerSnapshot(rounds = if (state.phase == Phase.LONG_BREAK) 0 else state.rounds)

    private fun record(state: TimerSnapshot, endedAt: Long, duration: Long, completed: Boolean): RecordedFocus {
        val startedAt = requireNotNull(state.startedAt)
        return RecordedFocus(startedAt, endedAt.coerceAtLeast(startedAt), duration, completed, state.taskId, state.mode, state.course)
    }
}
