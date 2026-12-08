"""Verify existing Room migration SQL against the exported schemas using SQLite."""

import json
import re
import sqlite3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCHEMAS = ROOT / "app/schemas/app.focusplan.data.FocusDatabase"
MIGRATIONS = ROOT / "app/src/main/java/app/focusplan/data/FocusDatabase.kt"


def create_database(version):
    db = sqlite3.connect(":memory:")
    db.execute("PRAGMA foreign_keys=ON")
    entities = json.loads((SCHEMAS / f"{version}.json").read_text(encoding="utf-8"))["database"]["entities"]
    for entity in entities:
        for entry in [entity, *entity.get("indices", [])]:
            db.execute(entry["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
    return db


def table_names(db):
    return [r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name")]


def schema(db, table):
    columns = sorted(row[1:] for row in db.execute(f"PRAGMA table_info({table})"))
    foreign_keys = sorted(row[1:] for row in db.execute(f"PRAGMA foreign_key_list({table})"))
    indexes = sorted((r[1:], list(db.execute(f"PRAGMA index_info({r[1]})"))) for r in db.execute(f"PRAGMA index_list({table})"))
    return columns, foreign_keys, indexes


def verify(version):
    db = create_database(version)
    db.execute("INSERT INTO tags(id,name) VALUES (1,'math')")
    db.execute("INSERT INTO tasks(id,title,description,tagId,priority,estimateMinutes,plannedDay,dueAt,createdAt,completedAt) VALUES (2,'study','',1,'HIGH',15,100,1234,1,20)")
    db.execute("INSERT INTO countdowns(id,title,type,targetDay,notes,pinned,createdAt) VALUES (3,'exam','EXAM',101,'notes',1,2)")
    db.execute("INSERT INTO focus_sessions(id,startedAt,endedAt,durationMs,completed,taskId,day) VALUES (4,1000,91000,90000,1,2,100)")
    db.execute("INSERT INTO timer_state(id,phase,startedAt,pausedRemainingMs,durationMs,rounds,taskId) VALUES (1,'FOCUS',123,60000,90000,2,2)")
    if version >= 2:
        db.execute("UPDATE focus_sessions SET taskTitle='original name'")
    if version >= 4:
        db.execute("UPDATE tasks SET deletedAt=777 WHERE id=2")
        db.execute("INSERT INTO purged_completions(completedAt) VALUES (222)")
    if version >= 3:
        db.execute("UPDATE countdowns SET targetMinute=510")
        db.execute("UPDATE focus_sessions SET mode='STOPWATCH'")
        db.execute("UPDATE timer_state SET mode='SINGLE'")
    if version >= 6:
        db.execute("INSERT INTO courses (id,name,normalizedName,semester,normalizedSemester,notes,color,createdAt) VALUES (6,'Math','math','Fall','fall','','LAVENDER',1)")
        db.execute("INSERT INTO exam_plans (id,countdownId,courseId,title,examDay,reviewStartDay,dailyMinutes) VALUES (7,3,6,'exam',101,99,60)")
        db.execute("UPDATE tasks SET courseId=6,examPlanId=7,reviewLocked=1 WHERE id=2")
        db.execute("UPDATE focus_sessions SET courseId=6,courseTitle='original course'")
        db.execute("UPDATE timer_state SET courseId=6,courseTitle='active timer course'")
    old = {}
    for table in table_names(db):
        names = [row[1] for row in db.execute(f"PRAGMA table_info({table})")]
        select = f"SELECT {','.join(names)} FROM {table} ORDER BY id"
        old[select] = list(db.execute(select))

    source = MIGRATIONS.read_text(encoding="utf-8")
    for step in range(version, 7):
        block = source.split(f"val MIGRATION_{step}_{step + 1} =", 1)[1].split("\n        }", 1)[0]
        statements = re.findall(r'db\.execSQL\("([^"]+)"\)', block)
        assert statements, f"Missing migration SQL for {step}"
        for sql in statements:
            db.execute(sql)
    expected = create_database(7)
    assert table_names(db) == table_names(expected)
    for table in table_names(expected):
        assert schema(db, table) == schema(expected, table), table
    for select, rows in old.items():
        assert list(db.execute(select)) == rows, select
    assert db.execute("SELECT targetMinute FROM countdowns").fetchone() == (510 if version >= 3 else None,)
    assert db.execute("SELECT deletedAt FROM tasks").fetchone() == (777 if version >= 4 else None,)
    assert db.execute("SELECT mode FROM focus_sessions").fetchone() == ("STOPWATCH" if version >= 3 else "CYCLE",)
    assert db.execute("SELECT mode,elapsedMs,runningSince FROM timer_state").fetchone() == ("SINGLE" if version >= 3 else "CYCLE", 0, None)
    assert db.execute("SELECT courseId,examPlanId,reviewLocked FROM tasks").fetchone() == ((6, 7, 1) if version >= 6 else (None, None, 0))
    assert db.execute("SELECT courseId,courseTitle FROM timer_state").fetchone() == ((6, "active timer course") if version >= 6 else (None, None))
    assert db.execute("SELECT courseId,courseTitle FROM focus_sessions").fetchone() == ((6, "original course") if version >= 6 else (None, None))
    assert db.execute("SELECT COUNT(*) FROM courses").fetchone() == (int(version >= 6),)
    assert db.execute("SELECT COUNT(*) FROM exam_plans").fetchone() == (int(version >= 6),)
    for table in ("timetable_terms", "timetable_rules", "timetable_exceptions"):
        assert db.execute(f"SELECT COUNT(*) FROM {table}").fetchone() == (0,)
    assert not list(db.execute("PRAGMA foreign_key_check"))
    assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)
    db.close()
    expected.close()
    print(f"Room {version} -> 7: schema, indexes, references, existing rows and defaults verified.")


def verify_task_lifecycle():
    db = create_database(6)
    source = MIGRATIONS.read_text(encoding="utf-8")
    queries = {}
    for match in re.finditer(r'@Query\((?:"""(.*?)"""|"([^"]*)")\)\s+(?:suspend\s+)?fun (\w+)', source, re.S):
        queries[match[3]] = match[1] or match[2]

    def query(name, **args):
        return db.execute(queries[name], args)

    def purge(task_id):
        with db:
            for name in ("snapshotTrashedTitles", "archiveCompletionTimes", "removeTrashedRows"):
                query(name, id=task_id)

    for task_id in (1, 2, 3):
        db.execute("INSERT INTO tasks(id,title,description,priority,estimateMinutes,plannedDay,createdAt,completedAt) VALUES (?,?,'','LOW',20,5,1,?)",
                   (task_id, f"task-{task_id}", task_id * 100))
    for mode in ("SINGLE", "CYCLE", "STOPWATCH"):
        db.execute("INSERT INTO focus_sessions(taskId,startedAt,endedAt,durationMs,completed,day,mode) VALUES (1,1,601,600,1,5,?)", (mode,))
    db.execute("UPDATE focus_sessions SET taskTitle='old title' WHERE mode='CYCLE'")
    query("moveToTrash", id=1, now=2_000)
    assert {r[0] for r in query("tasks")} == {2, 3}
    assert len(list(query("sessions"))) == 3
    query("restoreTask", id=1)
    assert {r[0] for r in query("tasks")} == {1, 2, 3}
    query("moveToTrash", id=1, now=3_000)
    query("moveToTrash", id=2, now=4_000)
    purge(1)
    purge(1)  # retry does not record a second completion
    assert db.execute("SELECT COUNT(*) FROM tasks WHERE deletedAt IS NOT NULL").fetchone() == (1,)
    purge(None)
    assert {r[0] for r in query("allTasks")} == {3}
    assert sorted(r[0] for r in query("completionTimes")) == [100, 200, 300]
    rows = list(db.execute("SELECT mode,taskId,taskTitle,durationMs FROM focus_sessions ORDER BY mode"))
    assert rows == [("CYCLE", None, "old title", 600), ("SINGLE", None, "task-1", 600), ("STOPWATCH", None, "task-1", 600)]
    assert not list(db.execute("PRAGMA foreign_key_check"))
    db.close()
    print("Room DAO SQL: trash, restore, purge, clear, legacy snapshots and aggregate history verified.")


def verify_course_constraints():
    db = create_database(6)
    db.execute("INSERT INTO courses VALUES (1,'CS','2026 秋','cs','2026 秋',NULL,'','SKY',1,NULL)")
    db.execute("INSERT INTO courses VALUES (2,'CS','2027 春','cs','2027 春',NULL,'','SKY',1,NULL)")
    db.execute("UPDATE courses SET archivedAt=10 WHERE id=1")
    db.execute("INSERT OR IGNORE INTO courses VALUES (3,'cs','2026 秋','cs','2026 秋',NULL,'','SKY',1,NULL)")
    assert db.execute("SELECT COUNT(*) FROM courses").fetchone() == (2,)
    db.execute("INSERT INTO countdowns(id,title,type,targetDay,notes,pinned,createdAt) VALUES (1,'exam','EXAM',20,'',0,1)")
    db.execute("INSERT INTO exam_plans VALUES (1,1,1,'exam',20,10,60)")
    db.execute("INSERT OR IGNORE INTO exam_plans VALUES (2,1,1,'exam',20,10,60)")
    db.execute("INSERT INTO tasks(id,title,description,priority,estimateMinutes,plannedDay,createdAt,courseId,examPlanId,reviewLocked) VALUES (1,'chapter','','HIGH',30,15,1,1,1,1)")
    db.execute("DELETE FROM countdowns WHERE id=1")
    assert db.execute("SELECT countdownId,courseId,title,examDay FROM exam_plans").fetchall() == [(None,1,'exam',20)]
    assert db.execute("SELECT courseId,examPlanId,reviewLocked FROM tasks").fetchone() == (1,1,1)
    db.execute("INSERT INTO focus_sessions(startedAt,endedAt,durationMs,completed,taskId,day,mode,courseId,courseTitle) VALUES (1,1001,1000,1,1,15,'SINGLE',1,'CS')")
    db.execute("UPDATE courses SET name='renamed' WHERE id=1")
    db.execute("UPDATE tasks SET examPlanId=NULL,courseId=2 WHERE id=1")
    db.execute("DELETE FROM tasks WHERE id=1")
    assert db.execute("SELECT taskId,courseId,courseTitle FROM focus_sessions").fetchone() == (None,1,'CS')
    assert not list(db.execute("PRAGMA foreign_key_check"))
    db.close()
    print("Room SQL: unique course identity and exam linkage, archive and detached snapshot verified.")


def verify_review_transaction():
    db = create_database(6)
    source = MIGRATIONS.read_text(encoding="utf-8")
    queries = {}
    for match in re.finditer(r'@Query\("([^"]*)"\)\s+suspend fun (\w+)', source):
        queries[match[2]] = match[1]
    db.execute("INSERT INTO courses VALUES (1,'CS','2026 秋','cs','2026 秋',NULL,'','SKY',1,NULL)")
    db.execute("INSERT INTO countdowns(id,title,type,targetDay,notes,pinned,createdAt) VALUES (1,'exam','EXAM',20,'',0,1)")
    db.execute("INSERT INTO exam_plans VALUES (1,1,1,'exam',20,10,60)")
    insert_task = ("INSERT INTO tasks(id,title,description,priority,estimateMinutes,plannedDay,createdAt,courseId,examPlanId,completedAt,deletedAt,reviewLocked) "
                   "VALUES (?,'task','','MEDIUM',20,15,1,?,?,?,?,?)")
    for row in [(1,1,1,None,None,1), (2,1,1,60,None,0), (3,1,1,None,70,0),
                (4,None,None,None,None,0), (5,None,None,None,30,0), (6,None,None,30,None,0)]:
        db.execute(insert_task, row)
    assert [r[0] for r in db.execute(queries["reviewInputs"], dict(planId=1,start=10,end=20))] == [1,2,3,4]
    db.commit()
    try:
        with db:
            db.execute("UPDATE exam_plans SET courseId=NULL WHERE id=1")
            db.execute(queries["updateExamTaskCourses"], dict(courseId=None,planId=1))
            db.execute(insert_task, (7, None, 999, None, None, 0))
        raise AssertionError("Invalid batch committed")
    except sqlite3.IntegrityError:
        assert db.execute("SELECT courseId FROM exam_plans WHERE id=1").fetchone() == (1,)
        assert db.execute("SELECT DISTINCT courseId FROM tasks WHERE examPlanId=1").fetchall() == [(1,)]
    with db:
        db.execute("UPDATE exam_plans SET courseId=NULL WHERE id=1")
        db.execute(queries["updateExamTaskCourses"], dict(courseId=None,planId=1))
    assert db.execute("SELECT id,plannedDay,courseId FROM tasks WHERE examPlanId=1 ORDER BY id").fetchall() == [
        (1,15,None), (2,15,1), (3,15,1)
    ]
    backup = (MIGRATIONS.parent / "BackupRepository.kt").read_text(encoding="utf-8")
    mismatch = re.search(r'sql.query\("(SELECT 1 FROM tasks t JOIN exam_plans[^"]+)"\)', backup)[1]
    assert db.execute(mismatch).fetchone() is None
    db.execute("UPDATE tasks SET courseId=1 WHERE id=1")
    assert db.execute(mismatch).fetchone() == (1,)
    db.execute("UPDATE tasks SET courseId=NULL WHERE id=1")
    db.execute(queries["toggleTask"], dict(id=2,now=90))
    db.execute(queries["restoreTask"], dict(id=3))
    assert db.execute("SELECT id,plannedDay,estimateMinutes,completedAt,deletedAt,reviewLocked,courseId FROM tasks WHERE examPlanId=1 ORDER BY id").fetchall() == [
        (1,15,20,None,None,1,None), (2,15,20,None,None,0,None), (3,15,20,None,None,0,None)
    ]
    assert db.execute(mismatch).fetchone() is None
    assert not list(db.execute("PRAGMA foreign_key_check"))
    db.close()
    print("Room SQL: review inputs, atomic rollback, historical courses, reopen/restore and backup consistency verified.")


def verify_analytics_queries():
    db = create_database(6)
    source = (MIGRATIONS.parent / "StudyAnalyticsDao.kt").read_text(encoding="utf-8")
    queries = {name: sql for sql, name in re.findall(r'@Query\("([^"]+)"\)\s+suspend fun (\w+)', source)}
    db.execute("INSERT INTO courses VALUES (1,'历史课','2026 春','历史课','2026 春',NULL,'','SKY',1,10)")
    insert_task = ("INSERT INTO tasks(id,title,description,priority,estimateMinutes,createdAt,plannedDay,completedAt,deletedAt,courseId) "
                   "VALUES (?,'task','','HIGH',30,1,?,?,?,?)")
    db.executemany(insert_task, [(1, 11, 200, None, 1), (2, 10, 300, None, 1),
                                 (3, 11, 250, 260, None), (4, 12, None, None, 1)])
    db.execute("INSERT INTO purged_completions(completedAt) VALUES (250)")
    db.executemany("INSERT INTO focus_sessions(startedAt,endedAt,durationMs,completed,day,courseId) VALUES (1,100,?,?,?,?)",
                   [(70, 1, 11, 1), (20, 0, 11, 1), (10, 0, 11, None), (30, 1, 12, 1)])
    bounds = dict(fromDay=11, endDay=12)
    assert set(db.execute(queries["focus"], bounds)) == {(11, 1, 90, 1), (11, None, 10, 0)}
    assert list(db.execute(queries["planned"], bounds)) == [(11, 1, 1, 1)]
    assert sorted(r[0] for r in db.execute(queries["actual"], dict(fromMs=200, endMs=300))) == [200, 250, 250]
    db.execute("UPDATE courses SET name='当前课名' WHERE id=1")
    assert list(db.execute(queries["courses"])) == [(1, "当前课名", "2026 春")]
    assert not list(db.execute("PRAGMA foreign_key_check"))
    db.close()
    print("Room SQL: bounded analytics, course groups, recycle bin, purge and completion boundaries verified.")


def verify_timetable_constraints():
    db = create_database(7)
    db.execute("INSERT INTO courses (id,name,normalizedName,semester,normalizedSemester,notes,color,createdAt) VALUES (1,'Math','math','Fall','fall','','LAVENDER',1)")
    db.execute("INSERT INTO timetable_terms VALUES (1,'Fall',20000,20120)")
    db.execute("INSERT INTO timetable_rules VALUES (1,1,1,1,540,600,'A',1,12,'EVERY')")
    db.execute("INSERT INTO timetable_exceptions VALUES (1,1,20000,'MOVE',20002,600,660,'')")
    db.commit()
    for sql in (
        "INSERT INTO timetable_exceptions VALUES (2,1,20000,'CANCEL',NULL,NULL,NULL,NULL)",
        "UPDATE timetable_rules SET courseId=2 WHERE id=1",
        "DELETE FROM timetable_terms WHERE id=1",
    ):
        try:
            with db:
                db.execute(sql)
        except sqlite3.IntegrityError:
            pass
        else:
            raise AssertionError(sql)
    assert db.execute("SELECT targetDay, targetLocation FROM timetable_exceptions").fetchall() == [(20002, "")]
    assert db.execute("SELECT termId, courseId FROM timetable_rules").fetchall() == [(1, 1)]
    assert not list(db.execute("PRAGMA foreign_key_check"))
    db.close()
    print("Room SQL: timetable foreign keys, exception uniqueness and rollback verified.")


def verify_suggested_move():
    db = create_database(7)
    source = MIGRATIONS.read_text(encoding="utf-8")
    update = re.search(r'@Query\("([^"]+)"\)\s+suspend fun moveSuggestedTask', source)[1]
    db.execute("INSERT INTO tasks(id,title,description,priority,estimateMinutes,plannedDay,createdAt) VALUES (3,'4','notes','HIGH',60,100,1)")
    before = dict(zip([r[1] for r in db.execute("PRAGMA table_info(tasks)")], db.execute("SELECT * FROM tasks").fetchone()))
    args = dict(id=3, origin=100, target=101)
    assert db.execute(update, args).rowcount == 1
    assert db.execute(update, args).rowcount == 0
    assert tuple(dict(before, plannedDay=101).values()) == db.execute("SELECT * FROM tasks").fetchone()
    for field in ("completedAt", "deletedAt"):
        db.execute(f"UPDATE tasks SET {field}=5,plannedDay=100 WHERE id=3")
        assert db.execute(update, args).rowcount == 0
        db.execute(f"UPDATE tasks SET {field}=NULL WHERE id=3")
    db.close()
    print("Room SQL: confirmed move changes only plannedDay; stale, completed and deleted tasks rejected.")


if __name__ == "__main__":
    verify(1)
    verify(2)
    verify(3)
    verify(4)
    verify(5)
    verify(6)
    verify_task_lifecycle()
    verify_course_constraints()
    verify_review_transaction()
    verify_analytics_queries()
    verify_timetable_constraints()
    verify_suggested_move()
