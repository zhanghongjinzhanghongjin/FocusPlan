package app.focusplan

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.focusplan.domain.TimerAction
import app.focusplan.reminder.ACTION_OPEN_HISTORY
import app.focusplan.reminder.ACTION_OPEN_FOCUS
import app.focusplan.ui.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: PlannerViewModel by viewModels()
    private val workload: WorkloadViewModel by viewModels()
    private val reminders get() = (application as FocusPlanApp).reminders
    private val focusRequests = Channel<FocusDestination>(Channel.CONFLATED)
    private val focusFlow = focusRequests.receiveAsFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) routeIntent(intent)
        enableEdgeToEdge()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.timer.map { it.endsAt }.distinctUntilChanged().collectLatest { deadline ->
                    if (deadline != null) {
                        delay((deadline - System.currentTimeMillis()).coerceAtLeast(0))
                        model.timer(TimerAction.Sync)
                    }
                }
            }
        }
        setContent {
            val storedSettings by (application as FocusPlanApp).settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val settings = storedSettings ?: return@setContent
            val systemDark = isSystemInDarkTheme()
            val snackbar = remember { SnackbarHostState() }
            LaunchedEffect(model) { model.errors.collect { snackbar.showSnackbar(it) } }
            FocusPlanTheme(settings.theme, systemDark, settings.accent) {
                val colors = MaterialTheme.colorScheme
                val dark = LocalPlannerColors.current.dark
                LaunchedEffect(dark, colors) {
                    // Transparent bars reveal the themed surfaces behind edge-to-edge content.
                    val style = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, colors.inverseSurface.toArgb())
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                Box(Modifier.fillMaxSize().background(colors.background)) {
                    val startup by model.startup.collectAsStateWithLifecycle()
                    if (startup == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else if (startup == false) Button(onClick = model::refresh, modifier = Modifier.align(Alignment.Center)) {
                        Text("重新加载本地数据")
                    } else AppNavigation(
                        focusRequests = focusFlow,
                        today = { tasks, task, focus, events, stats, load ->
                            TodayScreen(model, tasks, task, focus, events, stats) { WorkloadSummary(workload, load) }
                        },
                        workload = { openTask -> WorkloadScreen(workload, openTask) },
                        tasks = { quickAdd, consume -> TasksScreen(model, quickAdd, consume) },
                        courses = { openCourse, openTimetable -> CoursesScreen(model, openCourse, openTimetable) },
                        timetable = { openCourse -> TimetableScreen(model, openCourse) },
                        course = { id, openTask, openExam -> CourseDetailScreen(model, id, openTask, openExam) },
                        focus = { FocusScreen(model) },
                        focusRecords = { FocusRecordsScreen(model) },
                        calendar = { CalendarScreen(model) },
                        profile = { settingsPage, history, trash -> ProfileScreen(model, settingsPage, history, trash) },
                        history = { TaskHistoryScreen(model) },
                        trash = { TrashScreen(model) },
                        avatar = { ProfileAvatar(settings, Modifier.size(36.dp)) },
                        events = { openPlans, fromEvent -> EventsScreen(model, openPlans, fromEvent) },
                        exams = { open, create -> ExamPlansScreen(model, open, create) },
                        exam = { existing, id, openTask, saved -> ExamPlanScreen(model, existing, id, openTask, saved) },
                        stats = { StatsScreen(model) },
                        settings = { SettingsScreen(model) }
                    )
                    NotificationPermission(model)
                    val completion by reminders.dialog.collectAsStateWithLifecycle()
                    completion?.let { event ->
                        AlertDialog(
                            onDismissRequest = reminders::dismiss,
                            title = { Text(event.title) },
                            text = { Text(event.message) },
                            confirmButton = { TextButton(onClick = reminders::dismiss) { Text("知道了") } },
                            dismissButton = {
                                TextButton(onClick = {
                                    reminders.dismiss()
                                    focusRequests.trySend(FocusDestination.RECORDS)
                                }) { Text("查看学习记录") }
                            }
                        )
                    }
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reminders.setResumed(true)
        model.refresh()
    }

    override fun onPause() {
        reminders.setResumed(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeIntent(intent)
    }

    private fun routeIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_FOCUS -> focusRequests.trySend(FocusDestination.TIMER)
            ACTION_OPEN_HISTORY -> focusRequests.trySend(FocusDestination.RECORDS)
        }
    }
}
