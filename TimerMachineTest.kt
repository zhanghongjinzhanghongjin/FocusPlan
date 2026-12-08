package app.focusplan.domain

import org.junit.Assert.*
import org.junit.Test

class TimerMachineTest {
    private val config = TimerConfig()
    private val minute = 60_000L

    @Test fun courseSurvivesPauseResumeAndSettlementAcrossAllModes() {
        val course = CourseAttribution(7, "线性代数")
        for (mode in TimerMode.entries) {
            val running = TimerMachine.step(TimerSnapshot(), TimerAction.Start(21, mode, minute, course), 100, config).state
            val paused = TimerMachine.step(running, TimerAction.Pause, 200, config).state
            val resumed = TimerMachine.step(paused.copy(), TimerAction.Resume, 400, config).state
            val finishAt = resumed.endsAt ?: 500L
            val action = if (mode == TimerMode.STOPWATCH) TimerAction.End else TimerAction.Sync
            val result = TimerMachine.step(resumed, action, finishAt, config)
            assertEquals(course, paused.course)
            assertEquals(course, resumed.course)
            assertEquals(course, result.record?.course)
            assertNull(result.state.course)
            assertNull(TimerMachine.step(result.state, TimerAction.Sync, finishAt, config).record)
        }
    }

    @Test fun stopwatchReconstructsElapsedTimeAndCommitsOnlyActiveIntervals() {
        val start = TimerMachine.step(TimerSnapshot(rounds = 2), TimerAction.Start(18, TimerMode.STOPWATCH), 100, config).state
        assertEquals(0, start.elapsed(100))
        assertNull(start.endsAt)
        val afterBackground = TimerMachine.step(start.copy(), TimerAction.Sync, minute + 100, config)
        assertNull(afterBackground.record)
        assertEquals(minute, afterBackground.state.elapsed(minute + 100))
        val paused = TimerMachine.step(start, TimerAction.Pause, minute + 100, config).state
        assertTrue(paused.paused)
        assertEquals(minute, paused.elapsed(12 * minute))
        val resumed = TimerMachine.step(paused.copy(), TimerAction.Resume, 20 * minute, config).state
        val done = TimerMachine.step(resumed.copy(), TimerAction.End, 20 * minute + 1234, config)
        assertEquals(RecordedFocus(100, 20 * minute + 1234, minute + 1234, true, 18, TimerMode.STOPWATCH), done.record)
        assertEquals(TimerSnapshot(rounds = 2), done.state)
        assertNull(TimerMachine.step(done.state, TimerAction.End, 21 * minute, config).record)
    }

    @Test fun discardingPausedOrRunningStopwatchPreservesRoundsAndWritesNoRecord() {
        val idle = TimerSnapshot(rounds = 3)
        val running = TimerMachine.step(idle, TimerAction.Start(null, TimerMode.STOPWATCH), minute, config).state
        val paused = TimerMachine.step(running, TimerAction.Pause, 2 * minute, config).state
        for (state in listOf(running, paused)) {
            val discarded = TimerMachine.step(state, TimerAction.Discard, 3 * minute, config)
            assertEquals(idle, discarded.state)
            assertNull(discarded.record)
        }
    }

    @Test fun customCountdownUsesHoursAndMinutesAndRecoversOnceWithoutStartingBreak() {
        assertNull(singleDurationMs(0, 0))
        assertNull(singleDurationMs(-1, 15))
        assertNull(singleDurationMs(0, 60))
        assertNull(singleDurationMs(100, 0))
        assertEquals(5999 * minute, singleDurationMs(99, 59))
        val duration = singleDurationMs(1, 15)
        assertEquals(75 * minute, duration)
        val idle = TimerSnapshot(rounds = 3)
        val start = TimerMachine.step(idle, TimerAction.Start(7, TimerMode.SINGLE, duration), 0, config).state
        val pause = TimerMachine.step(start, TimerAction.Pause, 10 * minute, config).state
        assertEquals(65 * minute, pause.remaining(60 * minute))
        val resume = TimerMachine.step(pause, TimerAction.Resume, 100 * minute, config).state
        val early = TimerMachine.step(resume, TimerAction.End, 105 * minute, config)
        assertEquals(RecordedFocus(0, 105 * minute, 15 * minute, false, 7, TimerMode.SINGLE), early.record)
        val expired = TimerMachine.step(resume.copy(), TimerAction.Sync, 180 * minute, config)
        assertEquals(RecordedFocus(0, 165 * minute, 75 * minute, true, 7, TimerMode.SINGLE), expired.record)
        assertEquals(Phase.FOCUS, expired.finishedPhase)
        assertEquals(idle, expired.state)
        assertNull(TimerMachine.step(expired.state, TimerAction.Sync, 200 * minute, config).record)
    }

    @Test fun fourCompletedFocusPhasesLeadToLongBreakThenManualStart() {
        var state = TimerSnapshot()
        var now = 1_000L
        repeat(4) { index ->
            state = TimerMachine.step(state, TimerAction.Start(8L), now, config).state
            now += 25 * minute
            val result = TimerMachine.step(state, TimerAction.Sync, now, config)
            assertEquals(RecordedFocus(now - 25 * minute, now, 25 * minute, true, 8L), result.record)
            state = result.state
            assertEquals(index + 1, state.rounds)
            assertEquals(if (index == 3) Phase.LONG_BREAK else Phase.SHORT_BREAK, state.phase)
            now += (if (index == 3) 15 else 5) * minute
            state = TimerMachine.step(state, TimerAction.Sync, now, config).state
            assertEquals(Phase.IDLE, state.phase)
        }
        assertEquals(0, state.rounds)
    }

    @Test fun pausedTimeIsExcludedAndResumeUsesRemainingDuration() {
        val start = TimerMachine.step(TimerSnapshot(), TimerAction.Start(null), minute, config).state
        val paused = TimerMachine.step(start, TimerAction.Pause, 6 * minute, config).state
        assertEquals(20 * minute, paused.remaining(90 * minute))
        assertNull(paused.endsAt)
        val resumed = TimerMachine.step(paused.copy(), TimerAction.Resume, 90 * minute, config).state
        val done = TimerMachine.step(resumed, TimerAction.Sync, 111 * minute, config)
        assertEquals(110 * minute, done.record?.endedAt)
        assertEquals(25 * minute, done.record?.durationMs)
    }

    @Test fun earlyEndWhilePausedSavesElapsedTimeWithoutAddingRound() {
        val start = TimerMachine.step(TimerSnapshot(rounds = 2), TimerAction.Start(null), 0, config).state
        val paused = TimerMachine.step(start, TimerAction.Pause, 3 * minute, config).state
        val done = TimerMachine.step(paused, TimerAction.End, 60 * minute, config)
        assertEquals(3 * minute, done.record?.durationMs)
        assertEquals(false, done.record?.completed)
        assertEquals(2, done.state.rounds)
        assertEquals(Phase.IDLE, done.state.phase)
    }

    @Test fun skippingLongBreakResetsCycleAndStaleAlarmDoesNotAdvanceNewRound() {
        val rest = TimerSnapshot(phase = Phase.LONG_BREAK, endsAt = 15 * minute, durationMs = 15 * minute, rounds = 4)
        val skipped = TimerMachine.step(rest, TimerAction.Skip, minute, config).state
        assertEquals(TimerSnapshot(), skipped)
        val next = TimerMachine.step(skipped, TimerAction.Start(null), minute, config).state
        assertNull(TimerMachine.step(next, TimerAction.Sync, 15 * minute, config).record)
    }

    @Test fun recoveryAfterBothDeadlinesWritesOneSessionAndReturnsToIdle() {
        val start = TimerMachine.step(TimerSnapshot(), TimerAction.Start(null), 0, config).state
        val done = TimerMachine.step(start.copy(), TimerAction.Sync, 60 * minute, config)
        assertEquals(25 * minute, done.record?.endedAt)
        assertEquals(Phase.IDLE, done.state.phase)
        assertEquals(Phase.SHORT_BREAK, done.finishedPhase)
        assertNull(TimerMachine.step(done.state, TimerAction.Sync, 60 * minute, config).record)
    }

    @Test fun oldFocusControlsCannotPauseOrEndAnAlreadyCommittedBreak() {
        val focus = TimerMachine.step(TimerSnapshot(), TimerAction.Start(null), 0, config).state
        val rest = TimerMachine.step(focus, TimerAction.Sync, 25 * minute, config).state
        for (action in listOf(TimerAction.Pause, TimerAction.End)) {
            val next = TimerMachine.step(rest, action, 26 * minute, config, expected = focus)
            assertEquals(rest, next.state)
            assertNull(next.record)
        }
    }
}
