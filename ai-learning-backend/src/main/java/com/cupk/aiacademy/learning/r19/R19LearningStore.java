package com.cupk.aiacademy.learning.r19;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Repository;

import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Repository
public class R19LearningStore {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public R19LearningStore(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @PostConstruct void migrate() throws SQLException {
        try (var connection = Objects.requireNonNull(db.getDataSource()).getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V013__r19_learning.sql"));
        }
    }

    boolean lockClass(int course, int group) {
        return !db.queryForList("SELECT id FROM t_teaching_class WHERE id=? AND course_id=? FOR UPDATE", Integer.class, group, course).isEmpty();
    }

    Receipt receipt(int student, String event) {
        return db.query("""
                SELECT fingerprint,completed,correct FROM r19_learning_receipt WHERE student_id=? AND event_id=?
                """, (row, index) -> new Receipt(row.getString("fingerprint"), row.getBoolean("completed"),
                row.getObject("correct", Boolean.class)), student, event).stream().findFirst().orElse(null);
    }

    void recordReceipt(int student, String event, Receipt receipt) {
        db.update("INSERT INTO r19_learning_receipt(student_id,event_id,fingerprint,completed,correct) VALUES(?,?,?,?,?)",
                student, event, receipt.fingerprint(), receipt.completed(), receipt.correct());
    }

    Progress progress(Scope scope, int student) {
        return db.query("""
                SELECT completed_at FROM r19_learning_progress WHERE course_id=? AND class_id=?
                  AND lesson_release_id=? AND activity_id=? AND activity_version=? AND student_id=?
                """, (row, index) -> new Progress(row.getTimestamp("completed_at") != null),
                scope.courseId(), scope.classId(), scope.lessonReleaseId(), scope.activityId(), scope.activityVersion(), student)
                .stream().findFirst().orElse(null);
    }

    void recordProgress(Scope scope, int student, Progress prior, boolean complete) {
        if (prior == null) {
            db.update("""
                    INSERT INTO r19_learning_progress(course_id,class_id,lesson_release_id,activity_id,activity_version,student_id,completed_at)
                    VALUES(?,?,?,?,?,?,CASE WHEN ? THEN CURRENT_TIMESTAMP ELSE NULL END)
                    """, scope.courseId(), scope.classId(), scope.lessonReleaseId(), scope.activityId(), scope.activityVersion(), student, complete);
        } else if (complete && !prior.completed()) {
            db.update("""
                    UPDATE r19_learning_progress SET completed_at=CURRENT_TIMESTAMP WHERE course_id=? AND class_id=?
                      AND lesson_release_id=? AND activity_id=? AND activity_version=? AND student_id=?
                    """, scope.courseId(), scope.classId(), scope.lessonReleaseId(), scope.activityId(), scope.activityVersion(), student);
        }
    }

    void recordAttempt(Scope scope, int lesson, int student, JsonNode answer, boolean correct) {
        db.update("""
                INSERT INTO r19_learning_attempt(course_id,class_id,lesson_id,lesson_release_id,activity_id,activity_version,student_id,answer_json,correct)
                VALUES(?,?,?,?,?,?,?,?,?)
                """, scope.courseId(), scope.classId(), lesson, scope.lessonReleaseId(), scope.activityId(), scope.activityVersion(),
                student, answer.toString(), correct);
    }

    List<Period> periods(int course, int group) {
        return db.query("""
                SELECT id,release_id,pointer_version,opened_at,closed_at FROM r19_publication_period
                WHERE course_id=? AND class_id=? ORDER BY pointer_version DESC
                """, (row, index) -> {
                    var closed = row.getTimestamp("closed_at");
                    return new Period(row.getString("id"), row.getString("release_id"), row.getInt("pointer_version"),
                            row.getTimestamp("opened_at").toInstant(), closed == null ? null : closed.toInstant());
                }, course, group);
    }

    List<Learner> roster(int group, Period period) {
        return db.query("""
                SELECT roster.student_id,COALESCE(NULLIF(u.nickname,''),u.username) AS display_name
                FROM (%s) roster LEFT JOIN t_user u ON u.id=roster.student_id ORDER BY roster.student_id
                """.formatted(rosterSql(period)), (row, index) -> new Learner(row.getInt("student_id"), row.getString("display_name")),
                rosterValue(group, period));
    }

    Map<ActivityKey, ProgressCount> progressCounts(int course, int group, Period period) {
        return db.query("""
                SELECT p.lesson_release_id,p.activity_id,p.activity_version,COUNT(*) AS participants,COUNT(p.completed_at) AS completed
                FROM r19_learning_progress p JOIN r19_release_lesson l ON l.course_release_id=? AND l.lesson_release_id=p.lesson_release_id
                WHERE p.course_id=? AND p.class_id=? AND p.student_id IN (%s)
                GROUP BY p.lesson_release_id,p.activity_id,p.activity_version
                """.formatted(rosterSql(period)), row -> {
                    var counts = new LinkedHashMap<ActivityKey, ProgressCount>();
                    while (row.next()) counts.put(new ActivityKey(row.getString(1), row.getString(2), row.getInt(3)),
                            new ProgressCount(row.getInt(4), row.getInt(5)));
                    return counts;
                }, period.releaseId(), course, group, rosterValue(group, period));
    }

    Map<ActivityKey, AttemptCount> attemptCounts(int course, int group, Period period) {
        return db.query("""
                SELECT s.lesson_release_id,s.activity_id,s.activity_version,first_attempt.correct AS initial_ok,
                       last_attempt.correct AS recent_ok,s.attempts,first_attempt.answer_json
                FROM (
                    SELECT a.lesson_release_id,a.activity_id,a.activity_version,a.student_id,
                           MIN(a.sequence_no) AS first_seq,MAX(a.sequence_no) AS last_seq,COUNT(*) AS attempts
                    FROM r19_learning_attempt a JOIN r19_release_lesson l
                      ON l.course_release_id=? AND a.lesson_release_id=l.lesson_release_id
                    WHERE a.course_id=? AND a.class_id=? AND a.student_id IN (%s)
                    GROUP BY a.lesson_release_id,a.activity_id,a.activity_version,a.student_id
                ) s JOIN r19_learning_attempt first_attempt ON first_attempt.sequence_no=s.first_seq
                    JOIN r19_learning_attempt last_attempt ON last_attempt.sequence_no=s.last_seq
                """.formatted(rosterSql(period)), row -> {
                    var counts = new LinkedHashMap<ActivityKey, AttemptCount>();
                    // Each row is one learner in the selected roster, regardless of how often they retried.
                    while (row.next()) {
                        var key = new ActivityKey(row.getString(1), row.getString(2), row.getInt(3));
                        boolean first = row.getBoolean("initial_ok");
                        boolean last = row.getBoolean("recent_ok");
                        var prior = counts.getOrDefault(key, new AttemptCount());
                        if (!first) {
                            String id = readAnswer(row.getString("answer_json")).path("optionId").asText("");
                            if (!id.isBlank()) prior.mistakes().merge(id, new Mistake(1, last ? 1 : 0),
                                    (a,b) -> new Mistake(a.count() + b.count(), a.corrected() + b.corrected()));
                        }
                        counts.put(key, new AttemptCount(prior.answered() + 1, prior.firstCorrect() + (first ? 1 : 0),
                                prior.lastCorrect() + (last ? 1 : 0), prior.attempts() + row.getLong("attempts"), prior.mistakes()));
                    }
                    return counts;
                }, period.releaseId(), course, group, rosterValue(group, period));
    }

    List<Attempt> attempts(int course, Integer group, String lessonVersion, String activity, Integer version, Integer student,
                           Period period, Long before, int limit) {
        var sql = new StringBuilder("""
                SELECT a.sequence_no,a.course_id,a.class_id,a.lesson_id,a.lesson_release_id,a.activity_id,a.activity_version,
                       a.student_id,a.answer_json,a.correct,a.accepted_at,c.class_name,c.course_id AS current_course_id,
                       CASE WHEN c.course_open=TRUE AND c.status=1 AND course.status=1 THEN TRUE ELSE FALSE END AS readable
                FROM r19_learning_attempt a LEFT JOIN t_teaching_class c ON c.id=a.class_id
                  LEFT JOIN t_course course ON course.id=c.course_id
                WHERE a.course_id=?
                """);
        var args = new ArrayList<Object>(List.of(course));
        filter(sql, args, "a.class_id", group);
        filter(sql, args, "a.lesson_release_id", lessonVersion);
        filter(sql, args, "a.activity_id", activity);
        filter(sql, args, "a.activity_version", version);
        filter(sql, args, "a.student_id", student);
        if (period != null) {
            sql.append(" AND a.student_id IN (").append(rosterSql(period)).append(")");
            args.add(rosterValue(group, period));
            sql.append(" AND EXISTS (SELECT 1 FROM r19_release_lesson l WHERE l.course_release_id=? AND l.lesson_release_id=a.lesson_release_id)");
            args.add(period.releaseId());
        }
        if (before != null) {
            sql.append(" AND a.sequence_no<?");
            args.add(before);
        }
        sql.append(" ORDER BY a.sequence_no DESC LIMIT ?");
        args.add(limit);
        return db.query(sql.toString(), (row, index) -> new Attempt(row.getLong("sequence_no"), row.getInt("class_id"),
                row.getString("class_name"), row.getObject("current_course_id", Integer.class), row.getBoolean("readable"),
                row.getInt("lesson_id"), row.getString("lesson_release_id"),
                row.getString("activity_id"), row.getInt("activity_version"), row.getInt("student_id"),
                readAnswer(row.getString("answer_json")), row.getBoolean("correct"), row.getTimestamp("accepted_at").toInstant()), args.toArray());
    }

    private static void filter(StringBuilder sql, List<Object> args, String column, Object value) {
        if (value == null) return;
        sql.append(" AND ").append(column).append("=?");
        args.add(value);
    }

    private static String rosterSql(Period period) {
        return period.closedAt() == null
                ? "SELECT DISTINCT student_id FROM t_class_student WHERE class_id=? AND status=1"
                : "SELECT student_id FROM r19_period_student WHERE period_id=?";
    }

    private static Object rosterValue(int group, Period period) {
        return period.closedAt() == null ? group : period.id();
    }

    private JsonNode readAnswer(String answer) {
        try { return json.readTree(answer); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("作答记录无法读取", ex); }
    }

    record Scope(int courseId, int classId, String lessonReleaseId, String activityId, int activityVersion) {}
    record ActivityKey(String lessonReleaseId, String activityId, int activityVersion) {}
    record Receipt(String fingerprint, boolean completed, Boolean correct) {}
    record Progress(boolean completed) {}
    record Period(String id, String releaseId, int pointerVersion, Instant openedAt, Instant closedAt) {}
    record Learner(int studentId, String displayName) {}
    record ProgressCount(int participants, int completed) {}
    record Mistake(int count, int corrected) {}
    record AttemptCount(int answered, int firstCorrect, int lastCorrect, long attempts, Map<String, Mistake> mistakes) {
        AttemptCount() { this(0, 0, 0, 0, new LinkedHashMap<>()); }
    }
    record Attempt(long sequence, int classId, String className, Integer currentCourse, boolean readable, int lessonId, String lessonReleaseId, String activityId,
                   int activityVersion, int studentId, JsonNode answer, boolean correct, Instant acceptedAt) {}
}
