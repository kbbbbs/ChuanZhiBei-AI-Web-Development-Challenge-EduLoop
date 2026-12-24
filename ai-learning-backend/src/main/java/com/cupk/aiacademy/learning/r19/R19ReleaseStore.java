package com.cupk.aiacademy.learning.r19;

import com.cupk.aiacademy.rag.RagAccessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Repository
public class R19ReleaseStore {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public R19ReleaseStore(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @PostConstruct
    public void migrate() throws SQLException {
        try (var connection = Objects.requireNonNull(db.getDataSource()).getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V012__r19_publications.sql"));
        }
    }

    public boolean managed(int courseId) { return head(courseId) != null; }

    public String head(int courseId) {
        return db.queryForList("SELECT release_id FROM r19_course_head WHERE course_id=?", String.class, courseId)
                .stream().findFirst().orElse(null);
    }

    public void setHead(int courseId, String releaseId) {
        if (db.update("UPDATE r19_course_head SET release_id=? WHERE course_id=?", releaseId, courseId) == 0) {
            db.update("INSERT INTO r19_course_head(course_id,release_id) VALUES(?,?)", courseId, releaseId);
        }
    }

    public Release release(int courseId, String id) {
        return db.query("""
                SELECT r.*,n.draft_name FROM r19_course_release r LEFT JOIN r19_release_name n ON n.release_id=r.id
                WHERE r.course_id=? AND r.id=?
                """, (row, index) -> new Release(row.getString("id"), row.getInt("course_id"), row.getObject("project_id", Long.class),
                row.getString("parent_id"), row.getString("state"), row.getString("draft_key"),
                row.getString("draft_name"), row.getTimestamp("created_at").toLocalDateTime()), courseId, id)
                .stream().findFirst().orElseThrow(() -> problem("404", "候选或发布版本不存在"));
    }

    public List<Release> releases(int courseId) {
        return db.query("""
                SELECT r.*,n.draft_name FROM r19_course_release r LEFT JOIN r19_release_name n ON n.release_id=r.id
                WHERE r.course_id=? ORDER BY r.created_at DESC,r.id DESC
                """, (row, index) -> new Release(row.getString("id"), courseId, row.getObject("project_id", Long.class),
                row.getString("parent_id"), row.getString("state"), row.getString("draft_key"),
                row.getString("draft_name"), row.getTimestamp("created_at").toLocalDateTime()), courseId);
    }

    public String createRelease(int courseId, Long projectId, String parentId, String state, String draftKey, List<LessonSnapshot> items) {
        String releaseId = id("course");
        db.update("INSERT INTO r19_course_release(id,course_id,project_id,parent_id,state,draft_key) VALUES(?,?,?,?,?,?)",
                releaseId, courseId, projectId, parentId, state, draftKey);
        if (projectId != null) db.update("""
                INSERT INTO r19_release_name(release_id,draft_name)
                SELECT ?,draft_name FROM r19_preparation_save WHERE project_id=?
                """, releaseId, projectId);
        for (int index = 0; index < items.size(); index++) {
            var item = items.get(index);
            var payload = write(item);
            var fingerprint = hash(payload);
            var versions = db.queryForList("SELECT id FROM r19_lesson_release WHERE lesson_id=? AND fingerprint=?",
                    String.class, item.lessonId(), fingerprint);
            String version = versions.isEmpty() ? id("lesson") : versions.getFirst();
            if (versions.isEmpty()) {
                db.update("INSERT INTO r19_lesson_release(id,lesson_id,fingerprint,lesson_json) VALUES(?,?,?,?)",
                        version, item.lessonId(), fingerprint, payload);
            }
            db.update("""
                    INSERT INTO r19_release_lesson(course_release_id,lesson_id,lesson_release_id,position_no) VALUES(?,?,?,?)
                    """, releaseId, item.lessonId(), version, index);
        }
        return releaseId;
    }

    public List<VersionedLesson> lessons(String courseReleaseId) {
        return db.query("""
                SELECT l.id,l.lesson_json FROM r19_release_lesson r JOIN r19_lesson_release l ON l.id=r.lesson_release_id
                WHERE r.course_release_id=? ORDER BY r.position_no
                """, (row, index) -> new VersionedLesson(row.getString("id"), read(row.getString("lesson_json"), LessonSnapshot.class)),
                courseReleaseId);
    }

    public VersionedLesson lesson(String courseReleaseId, int lessonId) {
        return db.query("""
                SELECT l.id,l.lesson_json FROM r19_release_lesson r JOIN r19_lesson_release l ON l.id=r.lesson_release_id
                WHERE r.course_release_id=? AND r.lesson_id=?
                """, (row, index) -> new VersionedLesson(row.getString("id"), read(row.getString("lesson_json"), LessonSnapshot.class)),
                courseReleaseId, lessonId).stream().findFirst().orElse(null);
    }

    VersionedLesson lessonVersion(int lessonId, String version) {
        return db.query("SELECT lesson_json FROM r19_lesson_release WHERE id=? AND lesson_id=?",
                (row, index) -> new VersionedLesson(version, read(row.getString(1), LessonSnapshot.class)),
                version, lessonId).stream().findFirst().orElse(null);
    }

    public Integer linkedCourse(long projectId) {
        return db.queryForList("SELECT course_id FROM r19_preparation_course WHERE project_id=?", Integer.class, projectId)
                .stream().findFirst().orElse(null);
    }

    public void linkCourse(long projectId, int courseId) {
        db.update("INSERT INTO r19_preparation_course(project_id,course_id) VALUES(?,?)", projectId, courseId);
    }

    public Integer linkedChapter(long projectId, String chapterKey) {
        return db.queryForList("SELECT chapter_id FROM r19_preparation_chapter_link WHERE project_id=? AND chapter_key=?",
                Integer.class, projectId, chapterKey).stream().findFirst().orElse(null);
    }

    public void linkChapter(long projectId, String chapterKey, int chapterId) {
        db.update("INSERT INTO r19_preparation_chapter_link(project_id,chapter_key,chapter_id) VALUES(?,?,?)", projectId, chapterKey, chapterId);
    }

    public List<LessonLink> lessonLinks(long projectId) {
        return db.query("SELECT lesson_key,lesson_id,new_anchor FROM r19_preparation_lesson_link WHERE project_id=?",
                (row, index) -> new LessonLink(row.getString("lesson_key"), row.getInt("lesson_id"), row.getBoolean("new_anchor")), projectId);
    }

    public void linkLesson(long projectId, String lessonKey, int lessonId, boolean newAnchor) {
        db.update("INSERT INTO r19_preparation_lesson_link(project_id,lesson_key,lesson_id,new_anchor) VALUES(?,?,?,?)",
                projectId, lessonKey, lessonId, newAnchor);
    }

    public Pointer pointer(int courseId, int classId) {
        return db.query("SELECT release_id,pointer_version,period_id FROM r19_class_release WHERE course_id=? AND class_id=?",
                (row, index) -> new Pointer(courseId, classId, row.getString("release_id"), row.getInt("pointer_version"),
                        row.getString("period_id")), courseId, classId).stream().findFirst().orElse(null);
    }

    public int pointerVersion(int courseId, int classId) {
        var current = pointer(courseId, classId);
        if (current != null) return current.version();
        return db.queryForObject("SELECT COALESCE(MAX(pointer_version),0) FROM r19_publication_period WHERE course_id=? AND class_id=?",
                Integer.class, courseId, classId);
    }

    public boolean hasHistory(int courseId, int classId, String releaseId) {
        return db.queryForObject("SELECT COUNT(*) FROM r19_publication_period WHERE course_id=? AND class_id=? AND release_id=?",
                Integer.class, courseId, classId, releaseId) > 0;
    }

    /** The caller has locked the course and the specific teaching class in the current transaction. */
    public Pointer switchPointer(int courseId, int classId, String releaseId) {
        var current = pointer(courseId, classId);
        if (current != null && releaseId.equals(current.releaseId())) return current;
        int nextVersion = pointerVersion(courseId, classId) + 1;
        if (current != null) closePeriod(current);
        String period = id("period");
        db.update("""
                INSERT INTO r19_publication_period(id,course_id,class_id,release_id,pointer_version) VALUES(?,?,?,?,?)
                """, period, courseId, classId, releaseId, nextVersion);
        if (current == null) {
            db.update("INSERT INTO r19_class_release(course_id,class_id,release_id,pointer_version,period_id) VALUES(?,?,?,?,?)",
                    courseId, classId, releaseId, nextVersion, period);
        } else {
            db.update("UPDATE r19_class_release SET release_id=?,pointer_version=?,period_id=? WHERE course_id=? AND class_id=?",
                    releaseId, nextVersion, period, courseId, classId);
        }
        return new Pointer(courseId, classId, releaseId, nextVersion, period);
    }

    public void closeAdmission(int courseId, int classId) {
        var current = pointer(courseId, classId);
        if (current == null) return;
        closePeriod(current);
        db.update("DELETE FROM r19_class_release WHERE course_id=? AND class_id=?", courseId, classId);
    }

    private void closePeriod(Pointer current) {
        if (db.update("UPDATE r19_publication_period SET closed_at=CURRENT_TIMESTAMP WHERE id=? AND closed_at IS NULL", current.periodId()) == 1) {
            db.update("""
                    INSERT INTO r19_period_student(period_id,student_id)
                    SELECT DISTINCT ?,student_id FROM t_class_student WHERE class_id=? AND status=1
                    """, current.periodId(), current.classId());
        }
    }

    public void withdraw(int courseId, String releaseId) {
        var release = release(courseId, releaseId);
        if ("WITHDRAWN".equals(release.state())) return;
        if (!"CANDIDATE".equals(release.state()) || db.queryForObject(
                "SELECT COUNT(*) FROM r19_publication_period WHERE course_id=? AND release_id=?", Integer.class, courseId, releaseId) > 0) {
            throw problem("409", "已开放的版本请使用班级正式回滚");
        }
        db.update("UPDATE r19_course_release SET state='WITHDRAWN' WHERE course_id=? AND id=?", courseId, releaseId);
        if (releaseId.equals(head(courseId))) {
            var ancestor = release(courseId, release.parentId());
            while ("WITHDRAWN".equals(ancestor.state())) ancestor = release(courseId, ancestor.parentId());
            setHead(courseId, ancestor.id());
        }
    }

    public String preview(int teacherId, String scope, JsonNode payload) {
        String token = id("check");
        var now = Instant.now();
        db.update("DELETE FROM r19_release_preview WHERE owner_id=? AND scope_key=? AND expires_at<=?", teacherId, scope, Timestamp.from(now));
        db.update("INSERT INTO r19_release_preview(token,owner_id,scope_key,payload_json,expires_at) VALUES(?,?,?,?,?)",
                token, teacherId, scope, write(payload), Timestamp.from(now.plusSeconds(900)));
        return token;
    }

    public JsonNode requirePreview(int teacherId, String scope, String token) {
        var payload = db.queryForList("""
                SELECT payload_json FROM r19_release_preview WHERE token=? AND owner_id=? AND scope_key=? AND expires_at>?
                """, String.class, token, teacherId, scope, Timestamp.from(Instant.now()));
        if (payload.isEmpty()) throw problem("409", "预览已失效，请重新检查版本");
        return read(payload.getFirst(), JsonNode.class);
    }

    public JsonNode receipt(int teacher, String scope, String requestKey, String fingerprint) {
        var rows = db.queryForList("""
                SELECT fingerprint,result_json FROM r19_release_command WHERE owner_id=? AND scope_key=? AND request_key=?
                """, teacher, scope, requestKey);
        if (rows.isEmpty()) return null;
        var row = rows.getFirst();
        if (!fingerprint.equals(row.get("fingerprint"))) throw problem("409", "同一个请求标识已经用于另一项操作");
        return read(String.valueOf(row.get("result_json")), JsonNode.class);
    }

    public void saveReceipt(int teacher, String scope, String requestId, String fingerprint, JsonNode result, String token) {
        db.update("""
                INSERT INTO r19_release_command(owner_id,scope_key,request_key,fingerprint,result_json) VALUES(?,?,?,?,?)
                """, teacher, scope, requestId, fingerprint, write(result));
        if (token != null) db.update("DELETE FROM r19_release_preview WHERE token=? AND owner_id=? AND scope_key=?", token, teacher, scope);
    }

    private <T> T read(String value, Class<T> type) {
        try { return json.readValue(value, type); }
        catch (JsonProcessingException invalid) { throw new IllegalStateException("课程版本数据无法读取", invalid); }
    }

    public String fingerprint(Object value) { return hash(write(value)); }

    private String write(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException invalid) { throw new IllegalStateException("课程版本数据无法保存", invalid); }
    }

    private static String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String id(String prefix) { return prefix + "-" + UUID.randomUUID(); }

    static RagAccessException problem(String code, String message) { return new RagAccessException(code, message); }

    public record Release(String id, int courseId, Long projectId, String parentId, String state, String draftKey,
                          String draftName, java.time.LocalDateTime createdAt) {}
    public record LessonSnapshot(int lessonId, int chapterId, String chapterTitle, String chapterDescription, String title,
                                 Integer duration, String resourceType, String resourceUrl, String videoUrl, Long videoResourceId,
                                 String legacyContent, JsonNode canonical) {
        public LessonSnapshot {
            // Jackson reads a JSON null into NullNode. Keep the legacy marker stable across releases.
            if (canonical != null && canonical.isNull()) canonical = null;
        }
    }
    public record VersionedLesson(String releaseId, LessonSnapshot snapshot) {}
    public record LessonLink(String lessonKey, int lessonId, boolean newAnchor) {}
    public record Pointer(int courseId, int classId, String releaseId, int version, String periodId) {}
}
