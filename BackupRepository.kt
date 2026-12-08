package app.focusplan.data

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.AtomicFile
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.focusplan.domain.Phase
import app.focusplan.domain.Priority
import app.focusplan.domain.TimerConfig
import app.focusplan.domain.TimerMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val MAX_BYTES = 32 * 1024 * 1024

internal data class BackupPreview(val payload: JSONObject) {
    val summary: String get() {
        val data = payload.getJSONObject("tables")
        val existing = "任务 ${data.getJSONArray("tasks").length()} 项，重要日期 ${data.getJSONArray("countdowns").length()} 项，专注记录 ${data.getJSONArray("focus_sessions").length()} 条"
        return "$existing，课表规则 ${data.getJSONArray("timetable_rules").length()} 条"
    }
}

internal class BackupRepository(
    private val context: Context,
    private val database: FocusDatabase,
    private val settings: SettingsRepository
) {
    private val mutex = Mutex()
    private val previous = AtomicFile(File(context.filesDir, "before-restore.fpbackup"))

    suspend fun export(uri: Uri, backup: Boolean) = withContext(Dispatchers.IO) {
        val bytes = mutex.withLock {
            finishPending()
            val payload = database.withTransaction { snapshot(database.openHelper.readableDatabase) }
            if (backup) envelope(payload) else payload.toString(2).toByteArray()
        }
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    }

    suspend fun preview(uri: Uri?): BackupPreview = withContext(Dispatchers.IO) {
        val stream = if (uri == null) previous.openRead() else requireNotNull(context.contentResolver.openInputStream(uri))
        val wrapper = JSONObject(stream.use { it.readLimited() }.toString(Charsets.UTF_8))
        require(wrapper.getString("format") == "FocusPlan.backup.1")
        val text = wrapper.getString("payload")
        require(digest(text.toByteArray()) == wrapper.getString("sha256"))
        val payload = JSONObject(text)
        val schema = payload.getInt("schema")
        val upgrade = backupUpgrade(schema)
        val preferences = payload.getJSONObject("settings")
        val encoded = if (schema < 7 || preferences.isNull("studyHours")) null else preferences.get("studyHours") as String
        val restored = restoredStudyHours(schema,preferences.has("studyHours"),encoded)
        preferences.put("studyHours",restored?.encode() ?: JSONObject.NULL)
        decodeSettings(preferences)
        val data = payload.getJSONObject("tables")
        require(data.keys().asSequence().toSet() == upgrade.sourceTables)
        for (table in upgrade.emptyTables) data.put(table, JSONArray())
        for ((table, columns) in upgrade.columns) {
            val rows = data.getJSONArray(table)
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                for ((column, default) in columns) {
                    require(!row.has(column))
                    row.put(column, default ?: JSONObject.NULL)
                }
            }
        }
        payload.put("schema", CURRENT_BACKUP_SCHEMA)
        backupTables.forEach { data.getJSONArray(it) }
        BackupPreview(payload)
    }

    // Persist the settings hand-off in the same transaction as the restored rows.
    // If the process dies after SQLite commits, the next launch repeats the DataStore write.
    suspend fun recover() = withContext(Dispatchers.IO) { mutex.withLock { finishPending() } }

    suspend fun restore(preview: BackupPreview) = withContext(Dispatchers.IO) {
        mutex.withLock {
            finishPending()
            val payload = preview.payload
            val incoming = payload.getJSONObject("tables")
            decodeSettings(payload.getJSONObject("settings"))
            database.withTransaction {
                val sql = database.openHelper.writableDatabase
                val safetyCopy = envelope(snapshot(sql))
                // Pending device notifications belong to the replaced timer, not the imported data.
                sql.execSQL("DELETE FROM pending_timer_completions")
                backupTables.asReversed().forEach { sql.execSQL("DELETE FROM `$it`") }
                backupTables.forEach { table -> insertRows(sql, table, incoming.getJSONArray(table)) }
                sql.query("PRAGMA foreign_key_check").use { require(!it.moveToFirst()) }
                sql.query("SELECT 1 FROM tasks t JOIN exam_plans p ON t.examPlanId=p.id WHERE t.completedAt IS NULL AND t.deletedAt IS NULL AND t.courseId IS NOT p.courseId LIMIT 1")
                    .use { require(!it.moveToFirst()) }
                sql.query("SELECT 1 FROM exam_plans p JOIN countdowns c ON p.countdownId=c.id WHERE c.type!='EXAM' OR p.title!=c.title OR p.examDay!=c.targetDay LIMIT 1")
                    .use { require(!it.moveToFirst()) }
                database.timetable().snapshot().validate()
                sql.execSQL("INSERT INTO restore_settings (id,payload) VALUES (1,?)",
                    arrayOf(payload.getJSONObject("settings").toString()))
                val stream = previous.startWrite()
                try {
                    stream.write(safetyCopy)
                    previous.finishWrite(stream)
                } catch (failure: Throwable) {
                    previous.failWrite(stream)
                    throw failure
                }
            }
            finishPending()
        }
    }

    private suspend fun finishPending() = database.withTransaction {
        val sql = database.openHelper.writableDatabase
        val payload = sql.query("SELECT payload FROM restore_settings WHERE id=1").use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        if (payload != null) {
            settings.replace(decodeSettings(JSONObject(payload)))
            sql.execSQL("DELETE FROM restore_settings WHERE id=1")
        }
    }

    private suspend fun snapshot(sql: SupportSQLiteDatabase): JSONObject {
        val data = JSONObject()
        for (table in backupTables) {
            val rows = JSONArray()
            sql.query("SELECT * FROM `$table` ORDER BY id").use { cursor ->
                while (cursor.moveToNext()) {
                    val row = JSONObject()
                    for ((index, column) in cursor.columnNames.withIndex()) {
                        row.put(column, when (cursor.getType(index)) {
                            Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                            Cursor.FIELD_TYPE_STRING -> cursor.getString(index)
                            else -> error("不支持的数据类型")
                        })
                    }
                    rows.put(row)
                }
            }
            data.put(table, rows)
        }
        return JSONObject().put("schema", CURRENT_BACKUP_SCHEMA).put("exportedAt", System.currentTimeMillis())
            .put("tables", data).put("settings", encodeSettings(settings.settings.first()))
    }

    private fun insertRows(sql: SupportSQLiteDatabase, table: String, rows: JSONArray) {
        val columns = linkedMapOf<String, String>()
        sql.query("PRAGMA table_info(`$table`)").use {
            while (it.moveToNext()) columns[it.getString(1)] = it.getString(2)
        }
        val names = columns.keys.joinToString { "`$it`" }
        val placeholders = columns.keys.joinToString { "?" }
        sql.compileStatement("INSERT INTO `$table` ($names) VALUES ($placeholders)").use { stmt ->
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                require(row.keys().asSequence().toSet() == columns.keys)
                validateRow(table, row)
                columns.entries.forEachIndexed { i, (name, type) ->
                    val value = row.get(name)
                    when {
                        value === JSONObject.NULL -> stmt.bindNull(i + 1)
                        type == "INTEGER" && (value is Long || value is Int) -> stmt.bindLong(i + 1, (value as Number).toLong())
                        type == "TEXT" && value is String -> stmt.bindString(i + 1, value)
                        else -> error("备份中的字段类型无效")
                    }
                }
                stmt.executeInsert()
            }
        }
    }

    private fun validateRow(table: String, row: JSONObject) {
        require(row.getLong("id") > 0 && row.get("id") !== JSONObject.NULL)
        when (table) {
            // Room reads these fields as Int. Check their SQLite values before mapping.
            "timetable_rules" -> {
                require(row.getLong("weekday") in 1..7 && row.getLong("startMinute") in 0..1439 &&
                    row.getLong("endMinute") in 1..1440 && row.getLong("firstWeek") in 1..Int.MAX_VALUE &&
                    row.getLong("lastWeek") in 1..Int.MAX_VALUE)
            }
            "timetable_exceptions" -> {
                require(row.isNull("targetStartMinute") || row.getLong("targetStartMinute") in 0..1439)
                require(row.isNull("targetEndMinute") || row.getLong("targetEndMinute") in 1..1440)
            }
            "tasks" -> {
                Priority.valueOf(row.getString("priority"))
                LocalDate.ofEpochDay(row.getLong("plannedDay"))
                require(row.getString("title").isNotBlank() && row.getLong("estimateMinutes") in 1..1440)
                require(row.getLong("reviewLocked") in 0..1)
            }
            "courses" -> {
                val name = row.getString("name")
                val semester = row.getString("semester")
                val normalizedName = app.focusplan.domain.normalizedCourseText(name)
                val normalizedSemester = app.focusplan.domain.normalizedCourseText(semester)
                require(name == name.trim() && semester == semester.trim())
                require(name.length in 1..80 && semester.length in 1..40)
                require(normalizedName.isNotEmpty() && normalizedName == row.getString("normalizedName"))
                require(normalizedSemester.isNotEmpty() && normalizedSemester == row.getString("normalizedSemester"))
                require(row.isNull("teacher") || row.getString("teacher").length <= 80)
                require(row.getString("notes").length <= 2000)
                CourseColor.valueOf(row.getString("color"))
            }
            "exam_plans" -> {
                LocalDate.ofEpochDay(row.getLong("examDay"))
                LocalDate.ofEpochDay(row.getLong("reviewStartDay"))
                require(row.getString("title").isNotBlank() && row.getLong("dailyMinutes") in 1..1440)
            }
            "tags" -> require(row.getString("name").isNotBlank())
            "countdowns" -> {
                LocalDate.ofEpochDay(row.getLong("targetDay"))
                require(row.isNull("targetMinute") || row.getLong("targetMinute") in 0..1439)
                require(row.getLong("pinned") in 0..1 && row.getString("title").isNotBlank())
            }
            "focus_sessions" -> {
                LocalDate.ofEpochDay(row.getLong("day"))
                TimerMode.valueOf(row.getString("mode"))
                require(row.getLong("durationMs") >= 0 && row.getLong("completed") in 0..1)
                require(row.getLong("endedAt") >= row.getLong("startedAt"))
            }
            "timer_state" -> {
                val phase = Phase.valueOf(row.getString("phase"))
                val mode = TimerMode.valueOf(row.getString("mode"))
                val duration = row.getLong("durationMs")
                require(row.getLong("id") == 1L && row.getLong("rounds") in 0..Int.MAX_VALUE && duration >= 0)
                require(row.getLong("elapsedMs") >= 0)
                if (phase != Phase.IDLE) {
                    require(!row.isNull("startedAt"))
                    if (mode == TimerMode.STOPWATCH) {
                        require(phase == Phase.FOCUS && row.isNull("endsAt") && row.isNull("pausedRemainingMs"))
                    } else {
                        require(duration > 0 && row.isNull("endsAt") != row.isNull("pausedRemainingMs"))
                        require(row.isNull("pausedRemainingMs") || row.getLong("pausedRemainingMs") in 0..duration)
                    }
                } else require(row.isNull("endsAt"))
            }
        }
    }

    private fun envelope(payload: JSONObject): ByteArray {
        val text = payload.toString()
        val result = JSONObject().put("format", "FocusPlan.backup.1")
            .put("sha256", digest(text.toByteArray())).put("payload", text).toString().toByteArray()
        require(result.size <= MAX_BYTES)
        return result
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun InputStream.readLimited(): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val count = read(chunk)
            if (count < 0) break
            require(out.size() + count <= MAX_BYTES)
            out.write(chunk, 0, count)
        }
        return out.toByteArray()
    }

    private fun encodeSettings(s: UserSettings) = JSONObject()
        .put("studyHours", s.studyHours?.encode() ?: JSONObject.NULL)
        .put("theme", s.theme.name).put("nickname", s.nickname).put("avatar", s.avatar)
        .put("vibrate", s.vibrate).put("notifications", s.notificationsEnabled)
        .put("accent", s.accent.name).put("sound", s.soundEnabled).put("tone", s.reminderTone.name)
        .put("focus", s.timer.focusMinutes).put("short", s.timer.shortMinutes)
        .put("long", s.timer.longMinutes).put("interval", s.timer.longInterval)

    private fun decodeSettings(j: JSONObject) = UserSettings(
        studyHours = if (j.isNull("studyHours")) null else
            app.focusplan.domain.StudyHours.decode(j.get("studyHours") as String),
        theme = ThemeMode.valueOf(j.getString("theme")), nickname = j.getString("nickname"),
        avatar = j.getString("avatar"), vibrate = j.getBoolean("vibrate"),
        accent = Accent.valueOf(j.optString("accent", Accent.MINT.name)),
        soundEnabled = j.optBoolean("sound", true),
        reminderTone = ReminderTone.valueOf(j.optString("tone", ReminderTone.NOTIFICATION.name)),
        notificationsEnabled = j.getBoolean("notifications"), timer = TimerConfig(
            j.getInt("focus"), j.getInt("short"), j.getInt("long"), j.getInt("interval")
        )
    )
}
